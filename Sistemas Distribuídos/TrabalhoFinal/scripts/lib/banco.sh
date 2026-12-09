#!/usr/bin/env bash
# Abre o psql no banco RDS de um serviço (recargas | estacoes | pagamentos).
# Uso: scripts/db-<servico>.sh              -> mostra as tabelas e abre o psql interativo (\q para sair)
#      scripts/db-<servico>.sh "SELECT ..."  -> executa a consulta e sai
SERVICO="$1"; shift
CONTAINER=$(docker ps -q --filter "label=db_id=${SERVICO}-db" | head -1)
if [ -z "$CONTAINER" ]; then
    echo "Banco de '$SERVICO' não está rodando. Suba o sistema com ./scripts/start.sh" >&2
    exit 1
fi
PSQL=(docker exec -i "$CONTAINER" psql -U "$SERVICO" -d "$SERVICO")

if [ $# -gt 0 ]; then
    "${PSQL[@]}" -c "$*"
    exit $?
fi

declare -A DESCRICAO=(
    [recarga]="estado de cada recarga (a Saga): status, carregador, kW, kWh, valor"
    [evento_recarga]="histórico da Saga: transições, compensações, respostas tardias"
    [estacao]="estações: capacidade_kw e potencia_alocada_kw"
    [carregador]="carregadores: conector, potência, tarifa, status (DISPONIVEL/OCUPADO/MANUTENCAO)"
    [reserva]="reservas por operação: ATIVA, RECUSADA, LIBERADA, CONCLUIDA"
    [pagamento]="pagamentos por operação: AUTORIZADO, RECUSADO, CANCELADO, CAPTURADO"
    [mensagem_processada]="messageIds já processados (deduplicação / idempotência)"
    [outbox]="mensagens a publicar (PENDENTE) e já publicadas (PUBLICADA)"
)
echo "Banco do serviço: $SERVICO   (contêiner $(docker inspect -f '{{.Name}}' "$CONTAINER" | tr -d /))"
echo
printf "  %-22s %8s   %s\n" "TABELA" "LINHAS" "CONTEÚDO"
for tabela in $("${PSQL[@]}" -tAc "SELECT tablename FROM pg_tables WHERE schemaname='public' AND tablename <> 'flyway_schema_history' ORDER BY tablename"); do
    linhas=$("${PSQL[@]}" -tAc "SELECT count(*) FROM $tabela")
    printf "  %-22s %8s   %s\n" "$tabela" "$linhas" "${DESCRICAO[$tabela]:-}"
done
echo
echo "Exemplos:"
case "$SERVICO" in
    recargas)
        echo "  SELECT status, count(*) FROM recarga GROUP BY status;"
        echo "  SELECT id, status, codigo_carregador, energia_entregue_kwh, valor_total FROM recarga ORDER BY criado_em DESC LIMIT 10;"
        echo "  SELECT tipo, descricao FROM evento_recarga WHERE recarga_id = '<id>' ORDER BY id;"
        echo "  SELECT tipo, status, criado_em, publicado_em FROM outbox ORDER BY criado_em DESC LIMIT 10;" ;;
    estacoes)
        echo "  SELECT id, nome, capacidade_kw, potencia_alocada_kw FROM estacao ORDER BY id;"
        echo "  SELECT codigo, tipo_conector, potencia_maxima_kw, status FROM carregador ORDER BY id;"
        echo "  SELECT operacao_id, carregador_id, potencia_alocada_kw, status, motivo FROM reserva ORDER BY criado_em DESC LIMIT 10;"
        echo "  SELECT instancia, count(*) FROM mensagem_processada GROUP BY instancia;   -- carga por réplica" ;;
    pagamentos)
        echo "  SELECT operacao_id, status, valor_autorizado, valor_capturado, tentativas_gateway, motivo FROM pagamento ORDER BY criado_em DESC;"
        echo "  SELECT status, count(*) FROM pagamento GROUP BY status;"
        echo "  SELECT tipo, status, criado_em, publicado_em FROM outbox ORDER BY criado_em DESC LIMIT 10;" ;;
esac
echo "  \\d <tabela>   (colunas da tabela)      \\q   (sair)"
echo
exec docker exec -it "$CONTAINER" psql -U "$SERVICO" -d "$SERVICO"
