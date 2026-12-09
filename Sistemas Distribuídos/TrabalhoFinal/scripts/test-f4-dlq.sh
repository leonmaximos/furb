#!/usr/bin/env bash
# F4 - Mensagem venenosa: payloads inválidos na fila de Estações.
# Esperado: N tentativas (com backoff), depois DLQ; as demais mensagens seguem normalmente.
source "$(dirname "$0")/lib/comum.sh"
titulo "F4 - Mensagem venenosa e DLQ"
preparar

MID_ENV=$(python3 -c 'import uuid; print(uuid.uuid4())')
passo "Publicando 2 mensagens inválidas em estacoes-entrada"
aws sqs send-message --queue-url "$SQS_BASE/estacoes-entrada" --message-body 'isto nao e JSON {{{' >/dev/null
info "1) corpo que não é JSON"
aws sqs send-message --queue-url "$SQS_BASE/estacoes-entrada" --message-body "{\"messageId\":\"$MID_ENV\",\"correlationId\":\"veneno\",\"type\":\"ReservarCarregador\",\"version\":1,\"occurredAt\":\"2026-11-25T10:00:00Z\",\"payload\":{\"operacaoId\":\"veneno\",\"tipoConector\":\"CCS2\"}}" >/dev/null
info "2) envelope válido, payload sem estacaoId/potência/energia (messageId=$MID_ENV)"

passo "Enquanto isso, 3 recargas normais são solicitadas"
ev solicitar --estacao 1 --conector CCS2 --energia 15 --n 3 --concorrencia 3 > "$TMP/ids" 2>/dev/null
ev aguardar "$TMP/ids" --ate CONFIRMADA,RECUSADA,CANCELADA,EXPIRADA --timeout 40 > "$TMP/normais"
info "recargas normais: $(cat "$TMP/normais") (enquanto as venenosas ainda estão sendo retentadas)"

passo "Aguardando as mensagens inválidas chegarem à DLQ (4 recebimentos com backoff 2s, 4s, 8s, 16s)"
aguardar 90 "DLQ com 2 mensagens" '[ "$(contar_fila estacoes-entrada-dlq)" = 2 ]'
DLQ=$(contar_fila estacoes-entrada-dlq)
TENTATIVAS=$(for c in $(docker compose ps -q estacoes); do docker logs "$c" 2>&1; done | grep -c "Mensagem INVÁLIDA")
for c in $(docker compose ps -q estacoes); do docker logs "$c" 2>&1; done | grep "Mensagem INVÁLIDA" | sed 's/^/   | /' | cut -c1-200
passo "Conteúdo da DLQ (aws sqs receive-message --queue-url .../estacoes-entrada-dlq)"
aws sqs receive-message --queue-url "$SQS_BASE/estacoes-entrada-dlq" --max-number-of-messages 10 --visibility-timeout 1 \
    --attribute-names ApproximateReceiveCount --query 'Messages[].[Attributes.ApproximateReceiveCount, Body]' --output text | cut -c1-160 | sed 's/^/   /'

passo "Verificações"
checar "as 3 recargas normais foram CONFIRMADAS apesar das mensagens venenosas" '[ "$(jq -r .CONFIRMADA "$TMP/normais")" = 3 ]'
checar "2 mensagens na DLQ de Estações" '[ "$DLQ" = 2 ]'
checar "cada mensagem inválida foi tentada 4 vezes antes da DLQ (8 tentativas registradas)" '[ "$TENTATIVAS" -eq 8 ]'
checar "fila principal ficou vazia (sem loop infinito)" '[ "$(contar_fila estacoes-entrada)" = 0 ]'
checar "mensagens inválidas NÃO foram marcadas como processadas" \
  '[ "$(sql estacoes "SELECT count(*) FROM mensagem_processada WHERE message_id='"'$MID_ENV'"'")" = 0 ]'
checar "nenhuma reserva criada para a operação 'veneno'" '[ "$(sql estacoes "SELECT count(*) FROM reserva WHERE operacao_id='"'veneno'"'")" = 0 ]'
checar "invariantes preservadas" invariantes_ok
info "(a DLQ é esvaziada pelo scripts/reset.sh)"
resultado "F4 - Mensagem venenosa e DLQ"
