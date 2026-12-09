#!/usr/bin/env bash
# DESTRUTIVO: remove contêineres, rede e volumes do projeto, inclusive os contêineres Postgres
# criados pelo RDS do MiniStack e seus volumes. Use apenas para recomeçar do zero.
source "$(dirname "$0")/lib/comum.sh"
read -r -p "Isto apaga TODOS os dados do projeto recarga-ev. Digite 'sim' para continuar: " resposta
[ "$resposta" = "sim" ] || { echo "Cancelado."; exit 1; }
docker compose down -v
for db in recargas-db estacoes-db pagamentos-db; do
    for c in $(docker ps -aq --filter "label=db_id=$db" --filter "label=ministack=rds"); do docker rm -f "$c"; done
    for v in $(docker volume ls -q --filter "name=-instance-${db}-data"); do docker volume rm "$v"; done
done
echo "Ambiente removido."
