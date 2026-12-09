#!/usr/bin/env bash
# Executa os 8 cenários em sequência e mostra um resumo PASS/FAIL.
source "$(dirname "$0")/lib/comum.sh"
declare -a RESULTADOS
GERAL=0
for t in f1-compensacao f2-crash-consumidor f3-mensagem-duplicada f4-dlq f5-concorrencia \
         f6-broker-indisponivel f7-resposta-tardia f8-escalabilidade; do
    if "$RAIZ/scripts/test-$t.sh"; then RESULTADOS+=("${VERDE}PASS${FIM} $t"); else RESULTADOS+=("${VERMELHO}FAIL${FIM} $t"); GERAL=1; fi
done
titulo "Resumo"
printf '  %s\n' "${RESULTADOS[@]}"
exit $GERAL
