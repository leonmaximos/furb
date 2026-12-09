#!/usr/bin/env bash
# Funções comuns aos scripts de demonstração e teste.
# Requisitos no host: docker (com compose), aws (AWS CLI v2), python3, curl, jq.

set -uo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
LIB="$RAIZ/scripts/lib"
cd "$RAIZ" || exit 1

export AWS_ACCESS_KEY_ID=test AWS_SECRET_ACCESS_KEY=test AWS_DEFAULT_REGION=us-east-1
export AWS_ENDPOINT_URL=http://localhost:4566
export AWS_PAGER=""
API="${API:-http://localhost:8080}"
SQS_BASE="http://localhost:4566/000000000000"
FILAS=(recargas-entrada estacoes-entrada pagamentos-entrada recargas-entrada-dlq estacoes-entrada-dlq pagamentos-entrada-dlq)

VERDE=$'\e[32m'; VERMELHO=$'\e[31m'; AMARELO=$'\e[33m'; AZUL=$'\e[36m'; NEGRITO=$'\e[1m'; FIM=$'\e[0m'
FALHAS=0

titulo()  { echo; echo "${NEGRITO}${AZUL}=== $* ===${FIM}"; }
passo()   { echo "${AZUL}>>${FIM} $*"; }
info()    { echo "   $*"; }
aviso()   { echo "${AMARELO}!! $*${FIM}"; }
checar()  { # checar "descrição" condição(bash)
    local descricao="$1"; shift
    if eval "$@"; then echo "   ${VERDE}[ok]${FIM} $descricao"; else echo "   ${VERMELHO}[FALHOU]${FIM} $descricao"; FALHAS=$((FALHAS+1)); fi
}
resultado() { # resultado "Nome do cenário"
    echo
    if [ "$FALHAS" -eq 0 ]; then echo "${NEGRITO}${VERDE}PASS${FIM} - $1"; exit 0
    else echo "${NEGRITO}${VERMELHO}FAIL${FIM} - $1 ($FALHAS verificação(ões) falharam)"; exit 1; fi
}

ev() { python3 "$LIB/ev.py" "$@"; }

# Executa SQL no banco RDS de um serviço (recargas|estacoes|pagamentos) a partir do contêiner Postgres criado pelo RDS.
sql() {
    local servico="$1" consulta="$2" container
    container=$(docker ps -q --filter "label=db_id=${servico}-db" | head -1)
    if [ -z "$container" ]; then echo "ERRO: contêiner RDS de $servico não encontrado" >&2; return 1; fi
    docker exec -i "$container" psql -U "$servico" -d "$servico" -tAq -c "$consulta"
}

contar_fila() { # visíveis + em processamento
    aws sqs get-queue-attributes --queue-url "$SQS_BASE/$1" \
        --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible \
        --query '[Attributes.ApproximateNumberOfMessages, Attributes.ApproximateNumberOfMessagesNotVisible]' --output text 2>/dev/null \
        | awk '{print $1+$2}'
}

aguardar() { # aguardar <timeout_s> <descrição> <condição bash>
    local limite=$(( $(date +%s) + $1 )) descricao="$2"; shift 2
    while [ "$(date +%s)" -lt "$limite" ]; do
        if eval "$@" >/dev/null 2>&1; then return 0; fi
        sleep 1
    done
    aviso "timeout aguardando: $descricao"
    return 1
}

servicos_saudaveis() {
    curl -sf "$API/actuator/health" >/dev/null && curl -sf http://localhost:8082/health >/dev/null \
      && curl -sf http://localhost:8090/health >/dev/null \
      && [ "$(docker compose ps estacoes --format '{{.Health}}' | grep -c healthy)" -ge "${1:-1}" ]
}

aguardar_sistema() {
    passo "Aguardando serviços saudáveis"
    aguardar "${1:-180}" "serviços saudáveis" servicos_saudaveis "${2:-1}" || { echo "${VERMELHO}Sistema não ficou saudável${FIM}"; exit 1; }
    info "todos os serviços respondem ao health check"
}

estado_estacoes() {
    sql estacoes "SELECT e.id, e.capacidade_kw, e.potencia_alocada_kw,
        (SELECT count(*) FROM reserva r WHERE r.estacao_id = e.id AND r.status = 'ATIVA'),
        (SELECT count(*) FROM carregador c WHERE c.estacao_id = e.id AND c.status = 'OCUPADO')
        FROM estacao e ORDER BY e.id" | awk -F'|' '{printf "   estação %s: capacidade %s kW | alocada %s kW | reservas ativas %s | carregadores ocupados %s\n",$1,$2,$3,$4,$5}'
}

invariantes_ok() {
    local violacoes
    violacoes=$(sql estacoes "SELECT count(*) FROM estacao e WHERE e.potencia_alocada_kw > e.capacidade_kw
        OR e.potencia_alocada_kw <> COALESCE((SELECT sum(potencia_alocada_kw) FROM reserva r WHERE r.estacao_id = e.id AND r.status = 'ATIVA'), 0)
        OR (SELECT count(*) FROM reserva r WHERE r.estacao_id = e.id AND r.status = 'ATIVA')
           <> (SELECT count(*) FROM carregador c WHERE c.estacao_id = e.id AND c.status = 'OCUPADO')")
    local duplas
    duplas=$(sql estacoes "SELECT count(*) FROM (SELECT carregador_id FROM reserva WHERE status = 'ATIVA' GROUP BY carregador_id HAVING count(*) > 1) x")
    [ "$violacoes" = "0" ] && [ "$duplas" = "0" ]
}

# Reinicia o ambiente antes do cenário (pule com SEM_RESET=1).
preparar() {
    if [ "${SEM_RESET:-0}" != "1" ]; then "$RAIZ/scripts/reset.sh" >/dev/null || { echo "reset falhou"; exit 1; }; info "ambiente reiniciado (scripts/reset.sh)"; fi
    aguardar_sistema 180 2
}

# Recria o gateway com outra configuração (ex.: GATEWAY_TAXA_FALHA=1.0). Sem argumentos: padrão.
configurar_gateway() {
    env -u GATEWAY_TAXA_FALHA -u GATEWAY_LATENCIA_MS "$@" docker compose up -d gateway-pagamentos >/dev/null 2>&1
    aguardar 30 "gateway" "curl -sf http://localhost:8090/health" || exit 1
    info "gateway: $(curl -s http://localhost:8090/estatisticas | jq -c '{latenciaMs, taxaFalha}')"
}

gateway_stat() { curl -s http://localhost:8090/estatisticas | jq -r ".$1"; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
