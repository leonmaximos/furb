#!/usr/bin/env bash
# F2 - Serviço morre no meio: docker kill na réplica de Estações DURANTE a transação de reserva.
# Esperado: a transação não é confirmada; a mensagem volta após o visibility timeout e é processada
# por outra réplica (ou após o reinício); efeito aplicado uma única vez.
source "$(dirname "$0")/lib/comum.sh"
titulo "F2 - Consumidor morre durante o processamento"
preparar

passo "Subindo 2 réplicas de Estações com ATRASO_RESERVA_MS=6000 (janela para o kill dentro da transação)"
ATRASO_RESERVA_MS=6000 docker compose up -d --scale estacoes=2 estacoes >/dev/null 2>&1
aguardar_sistema 120 2

passo "Solicitando recarga na estação 1 (CCS2)"
ID=$(ev solicitar --estacao 1 --conector CCS2 --energia 20 2>/dev/null)
info "operação $ID"

passo "Esperando uma réplica ENTRAR na transação de reserva"
VITIMA=""
for _ in $(seq 1 30); do
    for c in $(docker compose ps -q estacoes); do
        if docker logs "$c" 2>&1 | grep "corr=$ID" | grep -q "Validando compatibilidade"; then VITIMA=$c; break 2; fi
    done
    sleep 0.5
done
[ -n "$VITIMA" ] || { echo "nenhuma réplica iniciou o processamento"; exit 1; }
NOME=$(docker inspect -f '{{.Name}}' "$VITIMA" | tr -d /)
info "réplica processando: $NOME (${VITIMA:0:12})"
docker logs "$VITIMA" 2>&1 | grep "corr=$ID" | sed 's/^/   | /'

passo "docker kill $NOME (no meio da transação)"
docker kill "$VITIMA" >/dev/null
RESERVAS_APOS_KILL=$(sql estacoes "SELECT count(*) FROM reserva WHERE operacao_id='$ID'")
info "reservas no banco logo após o kill: $RESERVAS_APOS_KILL (transação abortada pelo PostgreSQL)"

passo "Aguardando reentrega (visibility timeout de 10 s) e confirmação da recarga"
echo "$ID" > "$TMP/ids"
ev aguardar "$TMP/ids" --ate CONFIRMADA,RECUSADA,CANCELADA,EXPIRADA --timeout 90 >/dev/null
STATUS=$(ev status "$ID")
info "status: $STATUS"
PROCESSOU=$(sql estacoes "SELECT instancia FROM mensagem_processada WHERE tipo='ReservarCarregador'")
info "mensagem ReservarCarregador processada pela instância: $PROCESSOU"
for c in $(docker compose ps -q estacoes); do
    docker logs "$c" 2>&1 | grep "corr=$ID" | grep -E "recebimento nº|reservado" | sed "s/^/   | /"
done

passo "Verificações"
checar "nenhum efeito parcial gravado pela réplica morta" '[ "$RESERVAS_APOS_KILL" = 0 ]'
checar "recarga CONFIRMADA após a reentrega" '[ "$STATUS" = CONFIRMADA ]'
checar "exatamente 1 reserva para a operação" '[ "$(sql estacoes "SELECT count(*) FROM reserva WHERE operacao_id='"'$ID'"'")" = 1 ]'
checar "mensagem registrada uma única vez (mensagem_processada)" \
  '[ "$(sql estacoes "SELECT count(*) FROM mensagem_processada WHERE tipo='"'ReservarCarregador'"'")" = 1 ]'
checar "processada por OUTRA réplica (não a ${VITIMA:0:12}, que morreu)" '[ -n "$PROCESSOU" ] && [ "$PROCESSOU" != "${VITIMA:0:12}" ]'
checar "reentrega comprovada nos logs (recebimento nº 2)" \
  '[ -n "$(for c in $(docker compose ps -aq estacoes); do docker logs "$c" 2>&1; done | grep "corr=$ID" | grep "ReservarCarregador (recebimento nº 2")" ]'
checar "estação 1 com exatamente 1 carregador ocupado e 60 kW alocados" \
  '[ "$(sql estacoes "SELECT count(*) FROM carregador WHERE status='"'OCUPADO'"'")" = 1 ] && [ "$(sql estacoes "SELECT potencia_alocada_kw FROM estacao WHERE id=1")" = "60.00" ]'
checar "invariantes preservadas" invariantes_ok

passo "Restaurando réplicas com a configuração padrão"
env -u ATRASO_RESERVA_MS docker compose up -d --scale estacoes=2 estacoes >/dev/null 2>&1
aguardar_sistema 120 2
resultado "F2 - Consumidor morre no meio do processamento"
