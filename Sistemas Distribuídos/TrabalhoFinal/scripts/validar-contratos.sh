#!/usr/bin/env bash
# Valida as mensagens realmente publicadas (tabelas outbox) contra os JSON Schemas em contracts/.
# Rode depois de algum fluxo/cenário (ex.: após scripts/test-f1-compensacao.sh ou uso da interface).
source "$(dirname "$0")/lib/comum.sh"
titulo "Validação das mensagens reais contra contracts/ (JSON Schema)"
{ sql recargas "SELECT envelope FROM outbox"; sql estacoes "SELECT envelope FROM outbox"; sql pagamentos "SELECT envelope FROM outbox"; } > "$TMP/msgs.jsonl"
info "$(wc -l < "$TMP/msgs.jsonl") envelopes lidos das outboxes"
if docker run --rm -i -v "$RAIZ/contracts:/contracts:ro" recarga-ev/provisionador:1.0 python /contracts/validar.py < "$TMP/msgs.jsonl"; then
    FALHAS=0; else FALHAS=1; fi
resultado "Contratos"
