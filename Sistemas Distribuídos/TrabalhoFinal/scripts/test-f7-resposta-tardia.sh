#!/usr/bin/env bash
# F7 - Resposta tardia: latência do gateway (40 s) maior que o prazo da etapa de pagamento (30 s).
# Esperado: a operação EXPIRA e é compensada; quando a autorização chega atrasada, ela é cancelada;
# a operação nunca volta a CONFIRMADA.
source "$(dirname "$0")/lib/comum.sh"
titulo "F7 - Resposta tardia após a expiração"
preparar
PRAZO=$(docker exec recarga-ev-recargas printenv PRAZO_PAGAMENTO_SEGUNDOS)

passo "Configurando o gateway com GATEWAY_LATENCIA_MS=40000 (prazo da etapa de pagamento = ${PRAZO}s)"
configurar_gateway GATEWAY_LATENCIA_MS=40000

passo "Solicitando recarga na estação 1 (CCS2)"
ID=$(ev solicitar --estacao 1 --conector CCS2 --energia 20 2>/dev/null)
echo "$ID" > "$TMP/ids"
info "operação $ID"

passo "Aguardando a expiração da operação"
ev aguardar "$TMP/ids" --ate EXPIRADA,CONFIRMADA,CANCELADA --timeout 50 >/dev/null
STATUS_EXP=$(ev status "$ID")
PAG_NA_EXPIRACAO=$(sql pagamentos "SELECT count(*) FROM pagamento WHERE operacao_id='$ID' AND status='AUTORIZADO'")
info "status: $STATUS_EXP | autorização ainda não chegou (pagamentos AUTORIZADOS: $PAG_NA_EXPIRACAO)"
aguardar 15 "reserva liberada" '[ "$(sql estacoes "SELECT status FROM reserva WHERE operacao_id='"'$ID'"'")" = LIBERADA ]'
RESERVA_EXP=$(sql estacoes "SELECT status FROM reserva WHERE operacao_id='$ID'")
info "reserva em Estações: $RESERVA_EXP"

passo "Aguardando a resposta TARDIA do gateway e sua compensação"
aguardar 70 "pagamento cancelado" '[ "$(sql pagamentos "SELECT status FROM pagamento WHERE operacao_id='"'$ID'"'")" = CANCELADO ]'
aguardar 20 "resposta tardia registrada" '[ "$(sql recargas "SELECT count(*) FROM evento_recarga WHERE recarga_id='"'$ID'"' AND tipo='"'RESPOSTA_TARDIA'"'")" -ge 1 ]'
sleep 2
passo "Histórico da Saga"
sql recargas "SELECT to_char(criado_em,'HH24:MI:SS'), tipo, descricao FROM evento_recarga WHERE recarga_id='$ID' ORDER BY id" | sed 's/^/   /' | cut -c1-200
docker logs recarga-ev-pagamentos 2>&1 | grep "corr=$ID" | grep -E "AUTORIZADO|CANCELADA" | sed 's/^/   | /' | cut -c1-200

passo "Verificações"
checar "operação EXPIRADA antes de a autorização chegar" '[ "$STATUS_EXP" = EXPIRADA ] && [ "$PAG_NA_EXPIRACAO" = 0 ]'
checar "reserva compensada (LIBERADA) na expiração" '[ "$RESERVA_EXP" = LIBERADA ]'
checar "operação continua EXPIRADA (não foi reativada)" '[ "$(ev status "$ID")" = EXPIRADA ]'
checar "nunca passou por CONFIRMADA" '[ "$(sql recargas "SELECT count(*) FROM evento_recarga WHERE recarga_id='"'$ID'"' AND descricao LIKE '"'%-> CONFIRMADA%'"'")" = 0 ]'
checar "resposta tardia (PagamentoAutorizado) detectada pelo orquestrador" \
  '[ "$(sql recargas "SELECT count(*) FROM evento_recarga WHERE recarga_id='"'$ID'"' AND tipo='"'RESPOSTA_TARDIA'"' AND descricao LIKE '"'PagamentoAutorizado%'"'")" -ge 1 ]'
checar "autorização tardia CANCELADA em Pagamentos e no gateway" \
  '[ "$(sql pagamentos "SELECT status FROM pagamento WHERE operacao_id='"'$ID'"'")" = CANCELADO ] && [ "$(gateway_stat cancelamentos)" = 1 ]'
checar "nenhum carregador ocupado e potência devolvida" \
  '[ "$(sql estacoes "SELECT count(*) FROM carregador WHERE status='"'OCUPADO'"'")" = 0 ] && [ "$(sql estacoes "SELECT potencia_alocada_kw FROM estacao WHERE id=1")" = "0.00" ]'
checar "invariantes preservadas" invariantes_ok

passo "Restaurando o gateway para a configuração padrão"
configurar_gateway
resultado "F7 - Resposta tardia"
