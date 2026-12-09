-- Banco exclusivo do microsserviço Recargas (instância RDS recargas-db).

-- Estado da operação/Saga de recarga. O id da recarga é o correlationId de todas as mensagens.
CREATE TABLE recarga (
    id                          UUID PRIMARY KEY,
    cliente_id                  VARCHAR(60)    NOT NULL,
    estacao_id                  BIGINT         NOT NULL,
    tipo_conector               VARCHAR(20)    NOT NULL,
    potencia_maxima_veiculo_kw  NUMERIC(8, 2)  NOT NULL,
    energia_solicitada_kwh      NUMERIC(10, 3) NOT NULL,
    status                      VARCHAR(30)    NOT NULL,
    motivo                      VARCHAR(300),
    reserva_id                  UUID,
    carregador_id               BIGINT,
    codigo_carregador           VARCHAR(30),
    potencia_alocada_kw         NUMERIC(8, 2),
    preco_kwh                   NUMERIC(8, 2),
    valor_autorizado            NUMERIC(12, 2),
    autorizacao_id              VARCHAR(64),
    inicio_em                   TIMESTAMPTZ,
    fim_em                      TIMESTAMPTZ,
    energia_entregue_kwh        NUMERIC(10, 3),
    valor_total                 NUMERIC(12, 2),
    comprovante_chave           VARCHAR(200),
    expira_em                   TIMESTAMPTZ,
    criado_em                   TIMESTAMPTZ    NOT NULL,
    atualizado_em               TIMESTAMPTZ    NOT NULL
);
CREATE INDEX ix_recarga_aguardando ON recarga (expira_em)
    WHERE status IN ('AGUARDANDO_RESERVA', 'AGUARDANDO_PAGAMENTO');
CREATE INDEX ix_recarga_criado_em ON recarga (criado_em DESC);

-- Histórico das transições da Saga, compensações e respostas tardias.
CREATE TABLE evento_recarga (
    id          BIGSERIAL PRIMARY KEY,
    recarga_id  UUID         NOT NULL REFERENCES recarga (id),
    tipo        VARCHAR(30)  NOT NULL,   -- TRANSICAO, COMPENSACAO, COMPENSACAO_CONFIRMADA, RESPOSTA_TARDIA, INFO
    status      VARCHAR(30)  NOT NULL,   -- status da recarga após o evento
    descricao   VARCHAR(400) NOT NULL,
    criado_em   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_evento_recarga ON evento_recarga (recarga_id, id);

CREATE TABLE mensagem_processada (
    message_id    VARCHAR(64) PRIMARY KEY,
    tipo          VARCHAR(80) NOT NULL,
    instancia     VARCHAR(80) NOT NULL,
    processado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outbox (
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
CREATE INDEX ix_outbox_pendente ON outbox (criado_em) WHERE status = 'PENDENTE';
