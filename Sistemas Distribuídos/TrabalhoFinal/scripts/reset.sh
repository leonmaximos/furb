#!/usr/bin/env bash
# Retorna o sistema a um ESTADO INICIAL CONHECIDO, sem recriar a infraestrutura:
#  - para os microsserviços; esvazia as filas SQS e DLQs do projeto;
#  - apaga os dados operacionais dos 3 bancos (estações/carregadores voltam ao estado inicial);
#  - apaga os comprovantes do bucket do projeto;
#  - sobe os serviços de novo com a configuração PADRÃO (sem falhas injetadas, 2 réplicas de Estações).
# ATENÇÃO: destrutivo apenas para os DADOS deste projeto (filas, bancos e bucket do recarga-ev).
source "$(dirname "$0")/lib/comum.sh"
titulo "Reset do ambiente para o estado inicial"

passo "Garantindo que o MiniStack está conectado à rede (caso um cenário F6 tenha sido interrompido)"
docker start recarga-ev-ministack >/dev/null 2>&1
docker network connect --alias ministack recarga-ev-rede recarga-ev-ministack >/dev/null 2>&1 || true
aguardar 60 "MiniStack" "curl -sf http://localhost:4566/_ministack/health" || exit 1

passo "Parando microsserviços (MiniStack e bancos continuam no ar)"
docker compose stop recargas estacoes pagamentos gateway-pagamentos >/dev/null 2>&1

passo "Esvaziando filas SQS e DLQs"
for f in "${FILAS[@]}"; do aws sqs purge-queue --queue-url "$SQS_BASE/$f" >/dev/null && info "$f vazia"; done

passo "Limpando dados operacionais dos bancos"
sql recargas "TRUNCATE evento_recarga, recarga, mensagem_processada, outbox" && info "recargas-db limpo"
sql estacoes "TRUNCATE reserva, mensagem_processada, outbox;
              UPDATE carregador SET status = 'DISPONIVEL' WHERE status = 'OCUPADO';
              UPDATE estacao SET potencia_alocada_kw = 0" && info "estacoes-db limpo (carregadores disponíveis, potência zerada)"
sql pagamentos "TRUNCATE pagamento, mensagem_processada, outbox" && info "pagamentos-db limpo"

passo "Removendo comprovantes do bucket do projeto"
aws s3 rm s3://comprovantes-recarga-ev/comprovantes --recursive >/dev/null 2>&1; info "bucket limpo"

passo "Subindo serviços com a configuração padrão"
env -u GATEWAY_TAXA_FALHA -u GATEWAY_LATENCIA_MS -u ATRASO_RESERVA_MS -u ESTACOES_REPLICAS -u PRAZO_RESERVA_SEGUNDOS -u PRAZO_PAGAMENTO_SEGUNDOS \
    docker compose up -d --scale estacoes=2 >/dev/null 2>&1
aguardar_sistema 180 2
echo "${VERDE}Ambiente restaurado.${FIM}"
