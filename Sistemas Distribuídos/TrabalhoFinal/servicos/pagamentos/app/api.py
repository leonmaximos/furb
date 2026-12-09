"""API HTTP mínima (biblioteca padrão): health check e consultas para o painel."""
import json
import logging
import threading
from decimal import Decimal
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from . import config, db

log = logging.getLogger("api")


def _json_padrao(obj):
    if isinstance(obj, Decimal):
        return str(obj)
    return str(obj)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _responder(self, status, corpo):
        dados = json.dumps(corpo, default=_json_padrao).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(dados)))
        self.end_headers()
        self.wfile.write(dados)

    def do_GET(self):
        url = urlparse(self.path)
        try:
            if url.path == "/health":
                with db.conectar() as conn:
                    conn.execute("SELECT 1")
                self._responder(200, {"status": "UP", "instancia": config.INSTANCIA})
            elif url.path == "/api/resumo":
                self._responder(200, resumo())
            elif url.path == "/api/pagamentos":
                operacao = parse_qs(url.query).get("operacaoId", [None])[0]
                self._responder(200, listar(operacao))
            else:
                self._responder(404, {"erro": "não encontrado"})
        except Exception as erro:
            log.warning("Erro na API: %r", erro)
            self._responder(503, {"status": "DOWN", "erro": str(erro)})


def resumo():
    with db.conectar() as conn:
        por_status = dict(conn.execute("SELECT status, count(*) FROM pagamento GROUP BY status").fetchall())
        totais = conn.execute(
            "SELECT COALESCE(SUM(valor_autorizado) FILTER (WHERE status = 'AUTORIZADO'), 0), "
            "COALESCE(SUM(valor_capturado), 0) FROM pagamento").fetchone()
        return {
            "instancia": config.INSTANCIA,
            "pagamentosPorStatus": por_status,
            "valorAutorizadoEmAberto": totais[0],
            "valorCapturadoTotal": totais[1],
            "outboxPendentes": conn.execute("SELECT count(*) FROM outbox WHERE status = 'PENDENTE'").fetchone()[0],
            "mensagensProcessadas": conn.execute("SELECT count(*) FROM mensagem_processada").fetchone()[0],
        }


def listar(operacao_id=None):
    with db.conectar() as conn:
        sql = ("SELECT operacao_id, status, valor_autorizado, valor_capturado, autorizacao_gateway, motivo, "
               "tentativas_gateway, criado_em, atualizado_em FROM pagamento")
        parametros = ()
        if operacao_id:
            sql += " WHERE operacao_id = %s"
            parametros = (operacao_id,)
        sql += " ORDER BY criado_em DESC LIMIT 200"
        colunas = ["operacaoId", "status", "valorAutorizado", "valorCapturado", "autorizacaoGateway", "motivo",
                   "tentativasGateway", "criadoEm", "atualizadoEm"]
        return [dict(zip(colunas, linha)) for linha in conn.execute(sql, parametros).fetchall()]


def iniciar():
    servidor = ThreadingHTTPServer(("0.0.0.0", 8000), Handler)
    threading.Thread(target=servidor.serve_forever, name="api-http", daemon=True).start()
    log.info("API HTTP na porta 8000")
