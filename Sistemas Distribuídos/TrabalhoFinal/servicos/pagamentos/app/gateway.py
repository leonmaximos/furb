"""
Cliente HTTP do gateway de pagamento externo (simulado em outro contêiner).

Tolerância a falhas aplicada AQUI, no consumidor da dependência:
- timeout em cada chamada;
- retry limitado (GATEWAY_MAX_TENTATIVAS) com backoff exponencial para falhas TRANSITÓRIAS
  (5xx, timeout, conexão recusada);
- recusa de negócio (402) é DEFINITIVA e não é repetida;
- chave de idempotência = id da operação: repetir a chamada não autoriza o valor duas vezes.
"""
import json
import logging
import time
import urllib.error
import urllib.request

from . import config

log = logging.getLogger("gateway")


class FalhaTransitoria(Exception):
    pass


class ResultadoAutorizacao:
    def __init__(self, aprovada, autorizacao_id=None, motivo=None, tentativas=0):
        self.aprovada = aprovada
        self.autorizacao_id = autorizacao_id
        self.motivo = motivo
        self.tentativas = tentativas


def _post(caminho, corpo, timeout):
    req = urllib.request.Request(config.GATEWAY_URL + caminho, data=json.dumps(corpo).encode(),
                                 headers={"Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read() or b"{}")
    except urllib.error.HTTPError as erro:
        corpo_erro = json.loads(erro.read() or b"{}")
        if erro.code >= 500 or erro.code == 429:
            raise FalhaTransitoria(f"HTTP {erro.code}: {corpo_erro}") from erro
        return erro.code, corpo_erro
    except (urllib.error.URLError, TimeoutError, ConnectionError) as erro:
        raise FalhaTransitoria(f"{erro.__class__.__name__}: {erro}") from erro


def com_retry(operacao, descricao, max_tentativas=None, backoff_inicial=None, dormir=time.sleep):
    """Executa operacao() com retry limitado e backoff exponencial. Retorna (resultado, tentativas)."""
    max_tentativas = max_tentativas or config.GATEWAY_MAX_TENTATIVAS
    backoff = config.GATEWAY_BACKOFF_INICIAL_SEGUNDOS if backoff_inicial is None else backoff_inicial
    for tentativa in range(1, max_tentativas + 1):
        try:
            return operacao(), tentativa
        except FalhaTransitoria as erro:
            if tentativa == max_tentativas:
                log.warning("%s: falha transitória na tentativa %d/%d (%s). Desistindo",
                            descricao, tentativa, max_tentativas, erro)
                raise
            espera = backoff * 2 ** (tentativa - 1)
            log.warning("%s: falha transitória na tentativa %d/%d (%s). Retry em %.1f s",
                        descricao, tentativa, max_tentativas, erro, espera)
            dormir(espera)


def autorizar(operacao_id, valor):
    def chamar():
        return _post("/autorizacoes", {"chaveIdempotencia": operacao_id, "valor": float(valor)},
                     config.GATEWAY_TIMEOUT_SEGUNDOS)
    try:
        (status, corpo), tentativas = com_retry(chamar, "Autorização no gateway")
    except FalhaTransitoria as erro:
        return ResultadoAutorizacao(False, motivo=f"Gateway indisponível após "
                                    f"{config.GATEWAY_MAX_TENTATIVAS} tentativas ({erro})",
                                    tentativas=config.GATEWAY_MAX_TENTATIVAS)
    if status == 201 and corpo.get("status") == "APROVADA":
        return ResultadoAutorizacao(True, autorizacao_id=corpo["autorizacaoId"], tentativas=tentativas)
    return ResultadoAutorizacao(False, motivo=corpo.get("motivo", f"recusado pelo gateway (HTTP {status})"),
                                tentativas=tentativas)


def cancelar(autorizacao_id):
    (status, _), _ = com_retry(lambda: _post(f"/autorizacoes/{autorizacao_id}/cancelamento", {}, 10),
                               "Cancelamento no gateway")
    if status not in (200, 404):
        raise FalhaTransitoria(f"cancelamento retornou HTTP {status}")


def capturar(autorizacao_id, valor):
    (status, _), _ = com_retry(lambda: _post(f"/autorizacoes/{autorizacao_id}/captura",
                                             {"valor": float(valor)}, 10), "Captura no gateway")
    if status != 200:
        raise FalhaTransitoria(f"captura retornou HTTP {status}")
