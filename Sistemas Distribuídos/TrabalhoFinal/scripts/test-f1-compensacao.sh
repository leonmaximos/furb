#!/usr/bin/env bash
# F1 - Compensação: taxa de falha do gateway em 100%.
# Esperado: pagamento recusado após retries, reserva desfeita (carregador e potência liberados),
# cliente notificado (status CANCELADA com motivo).
source "$(dirname "$0")/lib/comum.sh"
titulo "F1 - Compensação (falha de 100% na dependência externa)"
preparar

passo "Configurando o gateway simulado com GATEWAY_TAXA_FALHA=1.0"
configurar_gateway GATEWAY_TAXA_FALHA=1.0

passo "Solicitando recarga na estação 1 (CCS2)"
ID=$(ev solicitar --estacao 1 --conector CCS2 --energia 20 2>/dev/null)
info "operação $ID (HTTP 202)"
echo "$ID" > "$TMP/ids"

passo "Aguardando estado final"
ev aguardar "$TMP/ids" --timeout 45 >/dev/null
STATUS=$(ev status "$ID")
info "status final: $STATUS"
aguardar 20 "confirmação da compensação" \
  "[ \"\$(sql recargas \"SELECT count(*) FROM evento_recarga WHERE recarga_id='$ID' AND tipo='COMPENSACAO_CONFIRMADA'\")\" = 1 ]"

passo "Histórico da Saga"
sql recargas "SELECT to_char(criado_em,'HH24:MI:SS'), tipo, descricao FROM evento_recarga WHERE recarga_id='$ID' ORDER BY id" | sed 's/^/   /'

passo "Verificações"
checar "recarga terminou CANCELADA (cliente notificado)" '[ "$STATUS" = CANCELADA ]'
checar "motivo informa a recusa do pagamento" '[ -n "$(ev recarga "$ID" | jq -r .motivo | grep -i "pagamento recusado")" ]'
checar "pagamento RECUSADO após 3 tentativas no gateway" \
  '[ "$(sql pagamentos "SELECT status||'"'"':'"'"'||tentativas_gateway FROM pagamento WHERE operacao_id='"'$ID'"'")" = "RECUSADO:3" ]'
checar "gateway registrou falhas simuladas (>= 3)" '[ "$(gateway_stat falhasSimuladas)" -ge 3 ]'
checar "compensação LiberarReserva enviada e confirmada" \
  '[ "$(sql recargas "SELECT count(*) FROM evento_recarga WHERE recarga_id='"'$ID'"' AND tipo IN ('"'COMPENSACAO','COMPENSACAO_CONFIRMADA'"')")" = 2 ]'
checar "reserva da operação está LIBERADA" '[ "$(sql estacoes "SELECT status FROM reserva WHERE operacao_id='"'$ID'"'")" = LIBERADA ]'
checar "nenhum carregador ocupado e potência da estação 1 devolvida (0 kW)" \
  '[ "$(sql estacoes "SELECT potencia_alocada_kw FROM estacao WHERE id=1")" = "0.00" ] && [ "$(sql estacoes "SELECT count(*) FROM carregador WHERE status='"'OCUPADO'"'")" = 0 ]'
checar "invariantes de energia/reserva preservadas" invariantes_ok

passo "Restaurando o gateway para a configuração padrão"
configurar_gateway
resultado "F1 - Compensação"
