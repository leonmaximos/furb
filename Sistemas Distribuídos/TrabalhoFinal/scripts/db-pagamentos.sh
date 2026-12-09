#!/usr/bin/env bash
# Abre o psql no banco do serviço pagamentos (mostra as tabelas antes). Com argumento, executa a consulta e sai.
# Ex.: scripts/db-pagamentos.sh        ou        scripts/db-pagamentos.sh "SELECT count(*) FROM outbox"
exec "$(dirname "$0")/lib/banco.sh" pagamentos "$@"
