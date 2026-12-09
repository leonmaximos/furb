#!/usr/bin/env bash
# Abre o psql no banco do serviço estacoes (mostra as tabelas antes). Com argumento, executa a consulta e sai.
# Ex.: scripts/db-estacoes.sh        ou        scripts/db-estacoes.sh "SELECT count(*) FROM outbox"
exec "$(dirname "$0")/lib/banco.sh" estacoes "$@"
