-- Banco exclusivo do microsserviço Estações (instância RDS estacoes-db).

CREATE TABLE estacao (
    id                  BIGINT PRIMARY KEY,
    nome                VARCHAR(120)  NOT NULL,
    cidade              VARCHAR(80)   NOT NULL,
    capacidade_kw       NUMERIC(8, 2) NOT NULL CHECK (capacidade_kw > 0),
    potencia_alocada_kw NUMERIC(8, 2) NOT NULL DEFAULT 0,
    -- Defesa em profundidade: mesmo que o código errasse, o banco recusa
    -- qualquer alocação que ultrapasse a capacidade energética da estação.
    CONSTRAINT ck_potencia_dentro_da_capacidade
        CHECK (potencia_alocada_kw >= 0 AND potencia_alocada_kw <= capacidade_kw)
);

CREATE TABLE carregador (
    id                 BIGINT PRIMARY KEY,
    estacao_id         BIGINT        NOT NULL REFERENCES estacao (id),
    codigo             VARCHAR(30)   NOT NULL UNIQUE,
    tipo_conector      VARCHAR(20)   NOT NULL,
    potencia_maxima_kw NUMERIC(8, 2) NOT NULL CHECK (potencia_maxima_kw > 0),
    preco_kwh          NUMERIC(8, 2) NOT NULL CHECK (preco_kwh > 0),
    status             VARCHAR(20)   NOT NULL
);

CREATE TABLE reserva (
    id                    UUID PRIMARY KEY,
    -- Uma operação de recarga gera no máximo uma reserva (idempotência de negócio).
    operacao_id           VARCHAR(64)   NOT NULL UNIQUE,
    estacao_id            BIGINT,
    carregador_id         BIGINT REFERENCES carregador (id),
    potencia_alocada_kw   NUMERIC(8, 2) NOT NULL DEFAULT 0,
    status                VARCHAR(20)   NOT NULL,
    motivo                VARCHAR(200),
    energia_entregue_kwh  NUMERIC(10, 3),
    criado_em             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    encerrado_em          TIMESTAMPTZ
);

-- Impede dupla reserva no nível do banco: um carregador só pode ter UMA reserva ATIVA.
CREATE UNIQUE INDEX ux_reserva_ativa_por_carregador ON reserva (carregador_id) WHERE status = 'ATIVA';

-- Deduplicação persistente (R1): o messageId é gravado na mesma transação do efeito.
CREATE TABLE mensagem_processada (
    message_id    VARCHAR(64) PRIMARY KEY,
    tipo          VARCHAR(80) NOT NULL,
    instancia     VARCHAR(80) NOT NULL,
    processado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Transactional Outbox: mensagens a publicar, gravadas junto com a alteração de negócio.
CREATE TABLE outbox (
    id             UUID PRIMARY KEY,           -- é o próprio messageId do envelope
    destino        VARCHAR(300) NOT NULL,      -- URL da fila SQS ou ARN do tópico SNS
    tipo           VARCHAR(80)  NOT NULL,
    correlation_id VARCHAR(64)  NOT NULL,
    envelope       TEXT         NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'PENDENTE',
    tentativas     INT          NOT NULL DEFAULT 0,
    ultimo_erro    VARCHAR(500),
    criado_em      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    publicado_em   TIMESTAMPTZ
);
CREATE INDEX ix_outbox_pendente ON outbox (criado_em) WHERE status = 'PENDENTE';
