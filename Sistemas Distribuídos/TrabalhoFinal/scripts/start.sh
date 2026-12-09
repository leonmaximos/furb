#!/usr/bin/env bash
# Sobe todo o ambiente (MiniStack + provisionamento + microsserviços) e aguarda ficar saudável.
source "$(dirname "$0")/lib/comum.sh"
titulo "Iniciando o sistema (docker compose up -d --build)"
docker compose up -d --build || exit 1
aguardar_sistema 300 2
echo
echo "${VERDE}Sistema no ar.${FIM}"
echo "  Interface web ........ http://localhost:8080"
echo "  API Recargas ......... http://localhost:8080/api/recargas"
echo "  Pagamentos (health) .. http://localhost:8082/health"
echo "  Gateway simulado ..... http://localhost:8090/estatisticas"
echo "  MiniStack ............ http://localhost:4566/_ministack/health"
