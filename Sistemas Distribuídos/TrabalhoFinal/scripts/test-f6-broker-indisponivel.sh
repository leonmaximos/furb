#!/usr/bin/env bash
# F6 - Broker fora do ar por 30 segundos.
# Esperado: a API continua aceitando (202) e grava na outbox; os serviços reconectam sozinhos;
# a outbox drena; nenhuma mensagem perdida (todas as recargas concluem a Saga).
#
# Como o broker é derrubado: o contêiner do MiniStack é DESCONECTADO da rede do projeto
# (docker network disconnect). Para os serviços, SQS/SNS ficam inalcançáveis (nem o DNS resolve).
# Não usamos "docker stop" no MiniStack porque, no emulador, o encerramento também remove os
# contêineres Postgres do RDS (na AWS real, SQS e RDS são independentes). Assim o cenário isola
# exatamente a falha do broker, como pede o enunciado.
source "$(dirname "$0")/lib/comum.sh"
titulo "F6 - Broker indisponível por 30 segundos"
preparar
INICIO=$(date -u +%Y-%m-%dT%H:%M:%SZ)
declare -A INICIADO
for s in recarga-ev-recargas recarga-ev-pagamentos $(docker compose ps --format '{{.Name}}' estacoes); do
    INICIADO[$s]=$(docker inspect -f '{{.State.StartedAt}}' "$s")
done

passo "docker network disconnect recarga-ev-rede recarga-ev-ministack  (broker fora do ar)"
docker network disconnect recarga-ev-rede recarga-ev-ministack
trap 'docker network connect --alias ministack recarga-ev-rede recarga-ev-ministack 2>/dev/null; rm -rf "$TMP"' EXIT
T0=$(date +%s)

passo "Solicitando 5 recargas com o broker FORA do ar"
ev solicitar --estacao 3 --conector TIPO2 --potencia 22 --energia 10 --n 5 --concorrencia 5 > "$TMP/ids" 2> "$TMP/http"
info "$(cat "$TMP/http")"
sleep 4
PEND=$(sql recargas "SELECT count(*) FROM outbox WHERE status='PENDENTE'")
info "outbox de Recargas com $PEND mensagem(ns) PENDENTE(S) aguardando o broker"
info "status das recargas: $(ev aguardar "$TMP/ids" --ate AGUARDANDO_RESERVA --timeout 2)"
docker logs --since "$INICIO" recarga-ev-recargas 2>&1 | grep -E "indisponível|PENDENTE" | tail -2 | sed 's/^/   | /' | cut -c1-200

RESTANTE=$(( 30 - ($(date +%s) - T0) ))
[ "$RESTANTE" -gt 0 ] && { passo "Mantendo o broker parado por mais ${RESTANTE}s"; sleep "$RESTANTE"; }
passo "docker network connect --alias ministack recarga-ev-rede recarga-ev-ministack (após $(( $(date +%s) - T0 ))s fora do ar)"
docker network connect --alias ministack recarga-ev-rede recarga-ev-ministack

passo "Aguardando reconexão automática e conclusão da Saga das 5 recargas"
ev aguardar "$TMP/ids" --ate CONFIRMADA,RECUSADA,CANCELADA,EXPIRADA --timeout 90 > "$TMP/resultado"
info "resultado: $(cat "$TMP/resultado")"
aguardar 30 "outboxes vazias" '[ "$(sql recargas "SELECT count(*) FROM outbox WHERE status='"'PENDENTE'"'")$(sql estacoes "SELECT count(*) FROM outbox WHERE status='"'PENDENTE'"'")$(sql pagamentos "SELECT count(*) FROM outbox WHERE status='"'PENDENTE'"'")" = 000 ]'
for s in recarga-ev-recargas recarga-ev-pagamentos $(docker compose ps --format '{{.Name}}' estacoes); do
    docker logs --since "$INICIO" "$s" 2>&1 | grep -E "restabelecida|disponível novamente" | tail -1 | sed "s/^/   | /" | cut -c1-200
done

passo "Verificações"
checar "API aceitou as 5 solicitações durante a queda (202)" '[ "$(wc -l < "$TMP/ids")" = 5 ]'
checar "mensagens ficaram retidas na outbox durante a queda" '[ "${PEND:-0}" -ge 5 ]'
checar "bancos RDS permaneceram no ar durante a queda do broker" '[ "$(docker ps -q --filter label=ministack=rds | wc -l)" = 3 ]'
checar "as 5 recargas foram CONFIRMADAS (nenhuma mensagem perdida)" '[ "$(jq -r ".CONFIRMADA // 0" "$TMP/resultado")" = 5 ]'
checar "outbox drenada nos 3 serviços" \
  '[ "$(sql recargas "SELECT count(*) FROM outbox WHERE status='"'PENDENTE'"'")$(sql estacoes "SELECT count(*) FROM outbox WHERE status='"'PENDENTE'"'")$(sql pagamentos "SELECT count(*) FROM outbox WHERE status='"'PENDENTE'"'")" = 000 ]'
for s in "${!INICIADO[@]}"; do
    checar "$s não foi reiniciado (reconectou sozinho)" '[ "$(docker inspect -f "{{.State.StartedAt}}" "$s")" = "${INICIADO[$s]}" ]'
done
checar "consumidores registraram a reconexão nos logs" \
  '[ "$(for s in recarga-ev-recargas recarga-ev-pagamentos; do docker logs --since "$INICIO" "$s" 2>&1; done | grep -c "restabelecida")" -ge 2 ]'
checar "invariantes preservadas" invariantes_ok
resultado "F6 - Broker indisponível"
