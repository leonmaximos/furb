#!/usr/bin/env bash
# F5 - Corrida pelo recurso: 100 requisições simultâneas para 10 carregadores (estação 3).
# Esperado: exatamente 10 sucessos; 90 recusadas; nenhuma dupla reserva; capacidade respeitada.
source "$(dirname "$0")/lib/comum.sh"
titulo "F5 - 100 requisições simultâneas para 10 unidades"
preparar

passo "Estado inicial da estação 3 (10 carregadores TIPO2 de 22 kW, capacidade 220 kW)"
estado_estacoes | grep "estação 3"

passo "Disparando 100 POST /api/recargas simultâneos (2 réplicas de Estações consumindo)"
ev solicitar --estacao 3 --conector TIPO2 --potencia 22 --energia 10 --n 100 --concorrencia 100 > "$TMP/ids" 2> "$TMP/http"
info "$(cat "$TMP/http")"

passo "Aguardando o resultado DEFINITIVO de cada solicitação"
ev aguardar "$TMP/ids" --ate CONFIRMADA,RECUSADA,CANCELADA,EXPIRADA --timeout 120 > "$TMP/resultado"
info "resultado: $(cat "$TMP/resultado")"
estado_estacoes | grep "estação 3"
info "réplicas: $(sql estacoes "SELECT string_agg(instancia||'='||n, ', ') FROM (SELECT instancia, count(*) n FROM mensagem_processada WHERE tipo='ReservarCarregador' GROUP BY instancia) x")"

passo "Verificações"
checar "100 respostas 202 Accepted" '[ "$(wc -l < "$TMP/ids")" = 100 ]'
checar "exatamente 10 recargas CONFIRMADAS" '[ "$(jq -r ".CONFIRMADA // 0" "$TMP/resultado")" = 10 ]'
checar "as outras 90 recusadas ou compensadas" '[ "$(jq -r "(.RECUSADA // 0) + (.CANCELADA // 0) + (.EXPIRADA // 0)" "$TMP/resultado")" = 90 ]'
checar "10 reservas ATIVAS em 10 carregadores DIFERENTES" \
  '[ "$(sql estacoes "SELECT count(*)||'"'"'/'"'"'||count(DISTINCT carregador_id) FROM reserva WHERE status='"'ATIVA'"' AND estacao_id=3")" = "10/10" ]'
checar "potência alocada = 220 kW <= capacidade 220 kW" '[ "$(sql estacoes "SELECT potencia_alocada_kw FROM estacao WHERE id=3")" = "220.00" ]'
checar "exatamente 10 pagamentos AUTORIZADOS" '[ "$(sql pagamentos "SELECT count(*) FROM pagamento WHERE status='"'AUTORIZADO'"'")" = 10 ]'
checar "100 comandos de reserva processados uma única vez cada" \
  '[ "$(sql estacoes "SELECT count(*) FROM mensagem_processada WHERE tipo='"'ReservarCarregador'"'")" = 100 ]'
checar "invariantes preservadas (sem dupla reserva, sem exceder capacidade)" invariantes_ok
resultado "F5 - Corrida pelo recurso"
