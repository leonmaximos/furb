#!/usr/bin/env bash
# Abre o psql no banco do serviço recargas (mostra as tabelas antes). Com argumento, executa a consulta e sai.
# Ex.: scripts/db-recargas.sh        ou        scripts/db-recargas.sh "SELECT count(*) FROM outbox"
exec "$(dirname "$0")/lib/banco.sh" recargas "$@"
