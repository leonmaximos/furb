"""
Mensageria do serviço Pagamentos: envelope, deduplicação, outbox e consumidor SQS.
Mesmas garantias dos serviços Java (ver ConsumidorSqs/PublicadorOutbox no código Java).
"""
import json
import logging
import threading
import time
import uuid
from datetime import datetime, timezone

import boto3
from botocore.config import Config
from botocore.exceptions import BotoCoreError, ClientError

from . import config, db
from .logs import definir_contexto

log = logging.getLogger("mensageria")

_boto_config = Config(connect_timeout=2, read_timeout=15, retries={"max_attempts": 2, "mode": "standard"})


def cliente_sqs():
    return boto3.client("sqs", endpoint_url=config.AWS_ENDPOINT_URL, region_name=config.AWS_REGION,
                        config=_boto_config)


class MensagemInvalida(Exception):
    """Mensagem que nunca poderá ser processada: vai para a DLQ após N recebimentos."""


CAMPOS_ENVELOPE = ("messageId", "correlationId", "type", "version", "occurredAt", "payload")


def ler_envelope(corpo):
    try:
        env = json.loads(corpo)
    except (json.JSONDecodeError, TypeError) as erro:
        raise MensagemInvalida(f"JSON inválido: {erro}") from erro
    if not isinstance(env, dict):
        raise MensagemInvalida("Envelope deve ser um objeto JSON")
    faltando = [c for c in CAMPOS_ENVELOPE if env.get(c) in (None, "")]
    if faltando:
        raise MensagemInvalida(f"Envelope incompleto, faltando: {', '.join(faltando)}")
    if not isinstance(env["payload"], dict):
        raise MensagemInvalida("payload deve ser um objeto")
    return env


def novo_envelope(tipo, correlation_id, payload):
    return {
        "messageId": str(uuid.uuid4()),
        "correlationId": correlation_id,
        "type": tipo,
        "version": 1,
        "occurredAt": datetime.now(timezone.utc).isoformat(),
        "payload": payload,
    }


def registrar_se_nova(conn, message_id, tipo):
    """INSERT do messageId na MESMA transação do efeito. False = mensagem duplicada."""
    cur = conn.execute(
        "INSERT INTO mensagem_processada (message_id, tipo, instancia) VALUES (%s, %s, %s) "
        "ON CONFLICT (message_id) DO NOTHING", (message_id, tipo, config.INSTANCIA))
    return cur.rowcount == 1


def ja_processada(conn, message_id):
    return conn.execute("SELECT 1 FROM mensagem_processada WHERE message_id = %s",
                        (message_id,)).fetchone() is not None


def registrar_outbox(conn, destino, tipo, correlation_id, payload):
    """Transactional Outbox: grava a mensagem junto com a alteração de negócio."""
    env = novo_envelope(tipo, correlation_id, payload)
    conn.execute(
        "INSERT INTO outbox (id, destino, tipo, correlation_id, envelope) VALUES (%s, %s, %s, %s, %s)",
        (env["messageId"], destino, tipo, correlation_id, json.dumps(env)))


class PublicadorOutbox(threading.Thread):
    """Publica as mensagens PENDENTES (FOR UPDATE SKIP LOCKED) e só então as marca PUBLICADA."""

    def __init__(self):
        super().__init__(name="publicador-outbox", daemon=True)
        self.sqs = cliente_sqs()
        self.falhas = 0

    def run(self):
        while True:
            try:
                self._publicar_lote()
            except Exception:
                log.exception("Erro no publicador da outbox")
                time.sleep(2)
            espera = 0.5 if self.falhas == 0 else min(10, 0.5 * 2 ** min(self.falhas, 5))
            time.sleep(espera)

    def _publicar_lote(self):
        with db.conectar() as conn, conn.transaction():
            linhas = conn.execute(
                "SELECT id, destino, tipo, envelope FROM outbox WHERE status = 'PENDENTE' "
                "ORDER BY criado_em LIMIT 50 FOR UPDATE SKIP LOCKED").fetchall()
            for id_, destino, tipo, envelope in linhas:
                try:
                    self.sqs.send_message(QueueUrl=destino, MessageBody=envelope, MessageAttributes={
                        "type": {"DataType": "String", "StringValue": tipo}})
                except (BotoCoreError, ClientError) as erro:
                    self.falhas += 1
                    conn.execute("UPDATE outbox SET tentativas = tentativas + 1, ultimo_erro = %s WHERE id = %s",
                                 (str(erro)[:490], id_))
                    log.warning("Falha ao publicar %s (%s): %s. Continua PENDENTE", tipo, id_,
                                erro.__class__.__name__)
                    return
                conn.execute("UPDATE outbox SET status = 'PUBLICADA', publicado_em = now() WHERE id = %s", (id_,))
                if self.falhas:
                    log.info("Mensageria disponível novamente: retomando publicação da outbox")
                self.falhas = 0


class ConsumidorSqs:
    """Long polling na fila de entrada. Ack (DeleteMessage) só após a transação local confirmar."""

    def __init__(self, processar):
        self.sqs = cliente_sqs()
        self.processar = processar

    def executar(self):
        log.info("Consumidor iniciado na fila %s", config.FILA_ENTRADA_URL)
        falhas = 0
        while True:
            try:
                resposta = self.sqs.receive_message(
                    QueueUrl=config.FILA_ENTRADA_URL, MaxNumberOfMessages=config.CONSUMIDOR_LOTE,
                    WaitTimeSeconds=10, AttributeNames=["ApproximateReceiveCount"])
            except (BotoCoreError, ClientError) as erro:
                falhas += 1
                espera = min(10, 0.5 * 2 ** min(falhas, 5))
                log.warning("Mensageria indisponível (%s). Nova tentativa em %.1f s", erro.__class__.__name__, espera)
                time.sleep(espera)
                continue
            if falhas:
                log.info("Conexão com a mensageria restabelecida após %d falhas", falhas)
                falhas = 0
            for mensagem in resposta.get("Messages", []):
                self._tratar(mensagem)

    def _tratar(self, mensagem):
        recebimentos = int(mensagem.get("Attributes", {}).get("ApproximateReceiveCount", "1"))
        try:
            env = ler_envelope(mensagem["Body"])
            definir_contexto(env["correlationId"], env["messageId"])
            log.info("Recebida %s (recebimento nº %d)", env["type"], recebimentos)
            self.processar(env)
            self._apagar(mensagem)
        except MensagemInvalida as erro:
            log.error("Mensagem INVÁLIDA (recebimento nº %d), não será removida; irá para a DLQ ao atingir "
                      "o limite: %s", recebimentos, erro)
            self._adiar(mensagem, recebimentos)
        except Exception as erro:  # falha técnica (banco, gateway etc.): tenta de novo depois
            log.error("Falha ao processar mensagem (recebimento nº %d): %r", recebimentos, erro)
            self._adiar(mensagem, recebimentos)
        finally:
            definir_contexto()

    def _apagar(self, mensagem):
        try:
            self.sqs.delete_message(QueueUrl=config.FILA_ENTRADA_URL, ReceiptHandle=mensagem["ReceiptHandle"])
        except (BotoCoreError, ClientError) as erro:
            # A transação já confirmou; se a mensagem voltar, a deduplicação a descarta.
            log.warning("Não foi possível remover a mensagem da fila: %s", erro)

    def _adiar(self, mensagem, recebimentos):
        """Backoff exponencial via visibility timeout (2, 4, 8... s, máx. 30)."""
        try:
            self.sqs.change_message_visibility(QueueUrl=config.FILA_ENTRADA_URL,
                                               ReceiptHandle=mensagem["ReceiptHandle"],
                                               VisibilityTimeout=min(30, 2 ** min(recebimentos, 5)))
        except (BotoCoreError, ClientError) as erro:
            log.warning("Não foi possível ajustar a visibilidade: %s", erro)
