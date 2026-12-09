"""
Regras do serviço Pagamentos (autorização, cancelamento e captura simulados).

Padrão de cada handler:
  1. leitura rápida (mensagem já processada? pagamento já existe?);
  2. chamada ao gateway FORA de transação (não segura locks enquanto espera a dependência lenta);
  3. transação curta: registra messageId + altera o pagamento + grava a resposta na outbox.
Se o processo morrer entre 2 e 3, a mensagem volta e o gateway é chamado de novo com a mesma
chave de idempotência, devolvendo a mesma autorização (nenhum valor é autorizado duas vezes).
"""
import logging
import uuid
from decimal import Decimal, InvalidOperation

from . import config, db, gateway
from .mensageria import MensagemInvalida, ja_processada, registrar_outbox, registrar_se_nova

log = logging.getLogger("pagamentos")


# ----------------------------------------------------------------------------- validação

def _texto(payload, campo):
    valor = payload.get(campo)
    if not isinstance(valor, str) or not valor.strip():
        raise MensagemInvalida(f"campo '{campo}' obrigatório (texto)")
    return valor


def _decimal(payload, campo, minimo=Decimal("0")):
    try:
        valor = Decimal(str(payload.get(campo)))
    except (InvalidOperation, TypeError, ValueError):
        raise MensagemInvalida(f"campo '{campo}' obrigatório (número)") from None
    if not valor.is_finite() or valor < minimo:
        raise MensagemInvalida(f"campo '{campo}' deve ser >= {minimo}")
    return valor.quantize(Decimal("0.01"))


def validar(env):
    if env["version"] != 1:
        raise MensagemInvalida(f"Versão não suportada de {env['type']}: {env['version']}")
    p = env["payload"]
    tipo = env["type"]
    if tipo == "AutorizarPagamento":
        return {"operacaoId": _texto(p, "operacaoId"), "clienteId": _texto(p, "clienteId"),
                "valor": _decimal(p, "valor", Decimal("0.01"))}
    if tipo == "CancelarAutorizacao":
        return {"operacaoId": _texto(p, "operacaoId"), "motivo": _texto(p, "motivo")}
    if tipo == "RecargaFinalizada":
        return {"operacaoId": _texto(p, "operacaoId"), "valorTotal": _decimal(p, "valorTotal")}
    raise MensagemInvalida(f"Tipo de mensagem desconhecido: {tipo}")


# ----------------------------------------------------------------------------- despacho

def processar(env):
    dados = validar(env)
    with db.conectar() as conn:
        if ja_processada(conn, env["messageId"]):
            log.info("Mensagem DUPLICADA ignorada: %s %s", env["type"], env["messageId"])
            return
        if env["type"] == "AutorizarPagamento":
            _autorizar(conn, env, dados)
        elif env["type"] == "CancelarAutorizacao":
            _cancelar(conn, env, dados)
        else:
            _capturar(conn, env, dados)


def _buscar(conn, operacao_id, para_atualizar=False):
    sql = ("SELECT id, status, autorizacao_gateway, valor_autorizado FROM pagamento WHERE operacao_id = %s"
           + (" FOR UPDATE" if para_atualizar else ""))
    return conn.execute(sql, (operacao_id,)).fetchone()


def _marcar_duplicada(conn, env):
    with conn.transaction():
        registrar_se_nova(conn, env["messageId"], env["type"])


# ----------------------------------------------------------------------------- autorização

def _autorizar(conn, env, d):
    op = d["operacaoId"]
    existente = _buscar(conn, op)
    if existente:
        # Já existe pagamento (ou lápide de cancelamento) para a operação: não chama o gateway.
        log.info("Operação %s já possui pagamento %s; AutorizarPagamento ignorado", op, existente[1])
        _marcar_duplicada(conn, env)
        return

    resultado = gateway.autorizar(op, d["valor"])   # pode demorar (latência configurável)

    conflito_autorizacao = None
    with conn.transaction():
        if not registrar_se_nova(conn, env["messageId"], env["type"]):
            log.info("Mensagem processada concorrentemente; descartando resultado")
            return
        status = "AUTORIZADO" if resultado.aprovada else "RECUSADO"
        inserido = conn.execute(
            "INSERT INTO pagamento (id, operacao_id, cliente_id, valor_autorizado, status, autorizacao_gateway, "
            "motivo, tentativas_gateway) VALUES (%s, %s, %s, %s, %s, %s, %s, %s) "
            "ON CONFLICT (operacao_id) DO NOTHING",
            (uuid.uuid4(), op, d["clienteId"], d["valor"], status, resultado.autorizacao_id,
             resultado.motivo, resultado.tentativas)).rowcount == 1
        if not inserido:
            # Um cancelamento chegou enquanto o gateway respondia: a autorização obtida é desfeita.
            conflito_autorizacao = resultado.autorizacao_id if resultado.aprovada else None
        elif resultado.aprovada:
            registrar_outbox(conn, config.FILA_RECARGAS_URL, "PagamentoAutorizado", env["correlationId"],
                             {"operacaoId": op, "autorizacaoId": resultado.autorizacao_id,
                              "valor": str(d["valor"])})
            log.info("Pagamento AUTORIZADO: R$ %s (%s, %d tentativa(s))", d["valor"], resultado.autorizacao_id,
                     resultado.tentativas)
        else:
            registrar_outbox(conn, config.FILA_RECARGAS_URL, "PagamentoRecusado", env["correlationId"],
                             {"operacaoId": op, "motivo": resultado.motivo})
            log.info("Pagamento RECUSADO: %s", resultado.motivo)
    if conflito_autorizacao:
        gateway.cancelar(conflito_autorizacao)
        log.info("Autorização %s obtida após cancelamento da operação: desfeita no gateway", conflito_autorizacao)


# ----------------------------------------------------------------------------- compensação

def _cancelar(conn, env, d):
    op = d["operacaoId"]
    atual = _buscar(conn, op)
    if atual and atual[1] == "AUTORIZADO":
        gateway.cancelar(atual[2])   # idempotente; feito antes da transação curta

    with conn.transaction():
        if not registrar_se_nova(conn, env["messageId"], env["type"]):
            return
        atual = _buscar(conn, op, para_atualizar=True)
        if atual is None:
            # Cancelamento chegou antes da autorização: lápide impede autorizar depois.
            conn.execute("INSERT INTO pagamento (id, operacao_id, valor_autorizado, status, motivo) "
                         "VALUES (%s, %s, 0, 'CANCELADO', %s)",
                         (uuid.uuid4(), op, "Cancelado antes da autorização: " + d["motivo"]))
            log.info("Operação %s sem pagamento: lápide CANCELADO registrada", op)
        elif atual[1] == "AUTORIZADO":
            conn.execute("UPDATE pagamento SET status = 'CANCELADO', motivo = %s, atualizado_em = now() "
                         "WHERE id = %s", (d["motivo"], atual[0]))
            log.info("Autorização %s CANCELADA (compensação): %s", atual[2], d["motivo"])
        elif atual[1] == "CAPTURADO":
            log.warning("Pagamento da operação %s já capturado; cancelamento não aplicável", op)
            return
        else:
            log.info("Pagamento da operação %s já está %s; nada a cancelar", op, atual[1])
        registrar_outbox(conn, config.FILA_RECARGAS_URL, "AutorizacaoCancelada", env["correlationId"],
                         {"operacaoId": op, "motivo": d["motivo"]})


# ----------------------------------------------------------------------------- captura (evento RecargaFinalizada)

def _capturar(conn, env, d):
    op = d["operacaoId"]
    atual = _buscar(conn, op)
    if atual and atual[1] == "AUTORIZADO":
        gateway.capturar(atual[2], d["valorTotal"])

    with conn.transaction():
        if not registrar_se_nova(conn, env["messageId"], env["type"]):
            return
        atual = _buscar(conn, op, para_atualizar=True)
        if atual is None or atual[1] != "AUTORIZADO":
            log.warning("RecargaFinalizada para operação %s com pagamento %s: nada a capturar",
                        op, atual[1] if atual else "inexistente")
            return
        valor = min(d["valorTotal"], atual[3])   # nunca cobra acima do pré-autorizado
        conn.execute("UPDATE pagamento SET status = 'CAPTURADO', valor_capturado = %s, atualizado_em = now() "
                     "WHERE id = %s", (valor, atual[0]))
        registrar_outbox(conn, config.FILA_RECARGAS_URL, "PagamentoCapturado", env["correlationId"],
                         {"operacaoId": op, "autorizacaoId": atual[2], "valorCapturado": str(valor)})
        log.info("Pagamento CAPTURADO: R$ %s (autorização %s)", valor, atual[2])
