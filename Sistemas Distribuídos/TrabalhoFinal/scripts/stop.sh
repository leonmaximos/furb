#!/usr/bin/env bash
# Para todos os contêineres do projeto preservando os dados (volumes).
source "$(dirname "$0")/lib/comum.sh"
docker compose stop
