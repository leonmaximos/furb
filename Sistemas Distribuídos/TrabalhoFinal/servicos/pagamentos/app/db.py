"""Acesso ao banco PostgreSQL do serviço (instância RDS pagamentos-db)."""
import logging
import time

import boto3
import psycopg

from . import config

log = logging.getLogger("db")

_url = None

ESQUEMA = """
CREATE TABLE IF NOT EXISTS pagamento (
    id                  UUID PRIMARY KEY,
    -- uma operação de recarga tem no máximo um pagamento (idempotência de negócio)
    operacao_id         VARCHAR(64)   NOT NULL UNIQUE,
    cliente_id          VARCHAR(60),
    valor_autorizado    NUMERIC(12,2) NOT NULL,
    valor_capturado     NUMERIC(12,2),
    status              VARCHAR(20)   NOT NULL,   -- AUTORIZADO, RECUSADO, CANCELADO, CAPTURADO
    autorizacao_gateway VARCHAR(64),
    motivo              VARCHAR(300),
    tentativas_gateway  INT           NOT NULL DEFAULT 0,
    criado_em           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    atualizado_em       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS mensagem_processada (
    message_id    VARCHAR(64) PRIMARY KEY,
    tipo          VARCHAR(80) NOT NULL,
    instancia     VARCHAR(80) NOT NULL,
    processado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS outbox (
    id             UUID PRIMARY KEY,
    destino        VARCHAR(300) NOT NULL,
    tipo           VARCHAR(80)  NOT NULL,
    correlation_id VARCHAR(64)  NOT NULL,
    envelope       TEXT         NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'PENDENTE',
    tentativas     INT          NOT NULL DEFAULT 0,
    ultimo_erro    VARCHAR(500),
    criado_em      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    publicado_em   TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS ix_outbox_pendente ON outbox (criado_em) WHERE status = 'PENDENTE';
"""


def descobrir_endpoint(tentativas=90):
    """Descobre host/porta do banco pela API do RDS (DescribeDBInstances), como na AWS real."""
    rds = boto3.client("rds", endpoint_url=config.AWS_ENDPOINT_URL, region_name=config.AWS_REGION)
    for tentativa in range(1, tentativas + 1):
        try:
            inst = rds.describe_db_instances(DBInstanceIdentifier=config.DB_INSTANCE_ID)["DBInstances"][0]
            if inst["DBInstanceStatus"] == "available":
                ep = inst["Endpoint"]
                log.info("Banco RDS '%s' descoberto em %s:%s", config.DB_INSTANCE_ID, ep["Address"], ep["Port"])
                return ep["Address"], ep["Port"]
            log.info("Instância RDS ainda em '%s'", inst["DBInstanceStatus"])
        except Exception as erro:  # MiniStack ou RDS ainda subindo
            log.warning("Aguardando RDS (tentativa %d): %s", tentativa, erro)
        time.sleep(2)
    raise RuntimeError("Instância RDS indisponível")


def _definir_url(tentativas=90):
    global _url
    host, porta = descobrir_endpoint(tentativas)
    _url = (f"host={host} port={porta} dbname={config.DB_NAME} "
            f"user={config.DB_USER} password={config.DB_PASSWORD} connect_timeout=5")


def inicializar():
    _definir_url()
    with conectar() as conn:
        with conn.transaction():
            conn.execute("SELECT pg_advisory_xact_lock(4242)")  # evita corrida se houver 2 réplicas
            conn.execute(ESQUEMA)
    log.info("Esquema do banco verificado")


def conectar():
    """Nova conexão. Se falhar (ex.: instância RDS recriada com outro endereço), redescobre o endpoint."""
    try:
        return psycopg.connect(_url)
    except psycopg.OperationalError as erro:
        log.warning("Falha ao conectar no banco (%s). Redescobrindo o endpoint pela API do RDS", erro)
        _definir_url(5)
        return psycopg.connect(_url)
