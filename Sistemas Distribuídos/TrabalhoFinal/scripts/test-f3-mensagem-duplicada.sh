#!/usr/bin/env bash
# F3 - Mensagem duplicada: republica 5 vezes as MESMAS mensagens (mesmo messageId) já processadas.
# Esperado: um único efeito (1 reserva, 1 autorização, nenhuma mensagem nova gerada).
source "$(dirname "$0")/lib/comum.sh"
titulo "F3 - Mensagem duplicada (mesmo messageId 5 vezes)"
preparar

passo "Criando uma recarga real e aguardando CONFIRMADA"
ID=$(ev solicitar --estacao 1 --conector CCS2 --energia 20 2>/dev/null)
echo "$ID" > "$TMP/ids"
ev aguardar "$TMP/ids" --ate CONFIRMADA --timeout 40 >/dev/null
info "operação $ID: $(ev status "$ID")"

passo "Lendo da outbox de Recargas os envelopes ORIGINAIS já publicados"
sql recargas "SELECT envelope FROM outbox WHERE correlation_id='$ID' AND tipo='ReservarCarregador'" > "$TMP/reservar.json"
sql recargas "SELECT envelope FROM outbox WHERE correlation_id='$ID' AND tipo='AutorizarPagamento'" > "$TMP/autorizar.json"
MID_RES=$(jq -r .messageId "$TMP/reservar.json"); MID_AUT=$(jq -r .messageId "$TMP/autorizar.json")
info "ReservarCarregador messageId=$MID_RES"
info "AutorizarPagamento messageId=$MID_AUT"

ANTES_OUTBOX_EST=$(sql estacoes "SELECT count(*) FROM outbox")
ANTES_OUTBOX_PAG=$(sql pagamentos "SELECT count(*) FROM outbox")
ANTES_AUT_GW=$(gateway_stat autorizacoesCriadas)
ANTES_KW=$(sql estacoes "SELECT potencia_alocada_kw FROM estacao WHERE id=1")

passo "Republicando cada mensagem 5 vezes diretamente nas filas SQS"
for i in 1 2 3 4 5; do
    aws sqs send-message --queue-url "$SQS_BASE/estacoes-entrada" --message-body "file://$TMP/reservar.json" >/dev/null
    aws sqs send-message --queue-url "$SQS_BASE/pagamentos-entrada" --message-body "file://$TMP/autorizar.json" >/dev/null
done
info "10 mensagens duplicadas enviadas"

passo "Aguardando as filas esvaziarem"
aguardar 60 "filas vazias" '[ "$(contar_fila estacoes-entrada)" = 0 ] && [ "$(contar_fila pagamentos-entrada)" = 0 ]'
sleep 2
DUP_EST=$(for c in $(docker compose ps -q estacoes); do docker logs "$c" 2>&1; done | grep -c "DUPLICADA ignorada: ReservarCarregador $MID_RES")
DUP_PAG=$(docker logs recarga-ev-pagamentos 2>&1 | grep -c "DUPLICADA ignorada: AutorizarPagamento $MID_AUT")
info "logs: Estações ignorou $DUP_EST duplicata(s); Pagamentos ignorou $DUP_PAG duplicata(s)"

passo "Verificações"
checar "Estações descartou as 5 duplicatas" '[ "$DUP_EST" -ge 5 ]'
checar "Pagamentos descartou as 5 duplicatas" '[ "$DUP_PAG" -ge 5 ]'
checar "messageId registrado uma única vez em cada serviço" \
  '[ "$(sql estacoes "SELECT count(*) FROM mensagem_processada WHERE message_id='"'$MID_RES'"'")" = 1 ] && [ "$(sql pagamentos "SELECT count(*) FROM mensagem_processada WHERE message_id='"'$MID_AUT'"'")" = 1 ]'
checar "exatamente 1 reserva e potência alocada inalterada ($ANTES_KW kW)" \
  '[ "$(sql estacoes "SELECT count(*) FROM reserva WHERE operacao_id='"'$ID'"'")" = 1 ] && [ "$(sql estacoes "SELECT potencia_alocada_kw FROM estacao WHERE id=1")" = "$ANTES_KW" ]'
checar "exatamente 1 pagamento e nenhuma autorização nova no gateway" \
  '[ "$(sql pagamentos "SELECT count(*) FROM pagamento WHERE operacao_id='"'$ID'"'")" = 1 ] && [ "$(gateway_stat autorizacoesCriadas)" = "$ANTES_AUT_GW" ]'
checar "nenhuma resposta nova gerada (outbox inalterada)" \
  '[ "$(sql estacoes "SELECT count(*) FROM outbox")" = "$ANTES_OUTBOX_EST" ] && [ "$(sql pagamentos "SELECT count(*) FROM outbox")" = "$ANTES_OUTBOX_PAG" ]'
checar "recarga continua CONFIRMADA" '[ "$(ev status "$ID")" = CONFIRMADA ]'
checar "invariantes preservadas" invariantes_ok
resultado "F3 - Mensagem duplicada"
