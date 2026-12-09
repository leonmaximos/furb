#!/usr/bin/env bash
# F8 - Escala horizontal: 3 réplicas de Estações consumindo a mesma fila.
# Esperado: carga dividida entre as réplicas, sem efeito duplicado.
source "$(dirname "$0")/lib/comum.sh"
titulo "F8 - Escala horizontal (3 réplicas do consumidor)"
preparar

passo "docker compose up -d --scale estacoes=3"
docker compose up -d --scale estacoes=3 --no-recreate estacoes >/dev/null 2>&1
aguardar_sistema 120 3
docker compose ps estacoes --format '   {{.Name}}  {{.Status}}'

passo "Disparando 60 solicitações simultâneas (estação 3)"
ev solicitar --estacao 3 --conector TIPO2 --potencia 22 --energia 10 --n 60 --concorrencia 60 > "$TMP/ids" 2>/dev/null
ev aguardar "$TMP/ids" --ate CONFIRMADA,RECUSADA,CANCELADA,EXPIRADA --timeout 120 > "$TMP/resultado"
info "resultado: $(cat "$TMP/resultado")"

passo "Distribuição das mensagens ReservarCarregador entre as réplicas (tabela mensagem_processada)"
sql estacoes "SELECT instancia, count(*) FROM mensagem_processada WHERE tipo='ReservarCarregador' GROUP BY instancia ORDER BY 1" \
    | awk -F'|' '{printf "   réplica %s: %s mensagens\n",$1,$2}'
REPLICAS=$(sql estacoes "SELECT count(DISTINCT instancia) FROM mensagem_processada WHERE tipo='ReservarCarregador'")

passo "Verificações"
checar "as 3 réplicas processaram mensagens (carga dividida)" '[ "$REPLICAS" = 3 ]'
checar "60 comandos processados exatamente uma vez" \
  '[ "$(sql estacoes "SELECT count(*) FROM mensagem_processada WHERE tipo='"'ReservarCarregador'"'")" = 60 ] && [ "$(sql estacoes "SELECT count(*) FROM reserva")" = 60 ]'
checar "exatamente 10 CONFIRMADAS e 50 RECUSADAS" '[ "$(jq -r ".CONFIRMADA // 0" "$TMP/resultado")" = 10 ] && [ "$(jq -r ".RECUSADA // 0" "$TMP/resultado")" = 50 ]'
checar "invariantes preservadas (sem efeito duplicado)" invariantes_ok

passo "Voltando para 2 réplicas"
docker compose up -d --scale estacoes=2 estacoes >/dev/null 2>&1
resultado "F8 - Escala horizontal"
