"""
Gateway de pagamento EXTERNO SIMULADO (dependência lenta/instável exigida pelo enunciado, R5).

Não é um microsserviço de negócio do sistema: representa um parceiro externo (adquirente).
- GATEWAY_LATENCIA_MS: latência de cada autorização (ms).
- GATEWAY_TAXA_FALHA: probabilidade (0.0 a 1.0) de responder 503 numa autorização.
Como gateways reais, aceita uma chave de idempotência: repetir a mesma autorização devolve
o mesmo resultado, sem autorizar o valor duas vezes.
Cancelamento e captura são rápidos e confiáveis (simplificação documentada).
"""
import json
import os
import random
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LATENCIA_MS = int(os.environ.get("GATEWAY_LATENCIA_MS", "300"))
TAXA_FALHA = float(os.environ.get("GATEWAY_TAXA_FALHA", "0.0"))
LIMITE_APROVACAO = float(os.environ.get("GATEWAY_LIMITE_APROVACAO", "2000"))

trava = threading.Lock()
autorizacoes = {}          # autorizacaoId -> dados
por_chave = {}             # chaveIdempotencia -> resposta (status http, corpo)
estatisticas = {"chamadasAutorizacao": 0, "falhasSimuladas": 0, "autorizacoesCriadas": 0,
                "cancelamentos": 0, "capturas": 0}


def log(msg):
    print(f"{time.strftime('%H:%M:%S')} [gateway-simulado] {msg}", flush=True)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _responder(self, status, corpo):
        dados = json.dumps(corpo).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(dados)))
        self.end_headers()
        self.wfile.write(dados)

    def _corpo(self):
        tamanho = int(self.headers.get("Content-Length", 0))
        return json.loads(self.rfile.read(tamanho) or b"{}")

    def do_GET(self):
        if self.path == "/health":
            self._responder(200, {"status": "UP"})
        elif self.path == "/estatisticas":
            with trava:
                self._responder(200, {**estatisticas, "latenciaMs": LATENCIA_MS, "taxaFalha": TAXA_FALHA})
        else:
            self._responder(404, {"erro": "não encontrado"})

    def do_POST(self):
        partes = self.path.strip("/").split("/")
        if partes == ["autorizacoes"]:
            self._autorizar(self._corpo())
        elif len(partes) == 3 and partes[0] == "autorizacoes" and partes[2] == "cancelamento":
            self._cancelar(partes[1])
        elif len(partes) == 3 and partes[0] == "autorizacoes" and partes[2] == "captura":
            self._capturar(partes[1], self._corpo())
        else:
            self._responder(404, {"erro": "não encontrado"})

    def _autorizar(self, corpo):
        chave = corpo.get("chaveIdempotencia")
        valor = float(corpo.get("valor", 0))
        with trava:
            estatisticas["chamadasAutorizacao"] += 1
        log(f"autorização chave={chave} valor={valor} (latência {LATENCIA_MS} ms, falha {TAXA_FALHA:.0%})")
        time.sleep(LATENCIA_MS / 1000)
        if random.random() < TAXA_FALHA:
            with trava:
                estatisticas["falhasSimuladas"] += 1
            log(f"FALHA SIMULADA (503) chave={chave}")
            self._responder(503, {"erro": "instabilidade simulada do gateway"})
            return
        with trava:
            if chave in por_chave:
                status, resposta = por_chave[chave]
                log(f"chave repetida {chave}: devolvendo resultado anterior (idempotente)")
            elif valor > LIMITE_APROVACAO:
                status, resposta = 402, {"status": "RECUSADA", "motivo": "limite de crédito excedido"}
                por_chave[chave] = (status, resposta)
            else:
                autorizacao_id = "aut-" + uuid.uuid4().hex[:12]
                autorizacoes[autorizacao_id] = {"valor": valor, "status": "APROVADA", "chave": chave}
                estatisticas["autorizacoesCriadas"] += 1
                status, resposta = 201, {"status": "APROVADA", "autorizacaoId": autorizacao_id}
                por_chave[chave] = (status, resposta)
        log(f"resposta {status} chave={chave}: {resposta}")
        self._responder(status, resposta)

    def _cancelar(self, autorizacao_id):
        with trava:
            aut = autorizacoes.get(autorizacao_id)
            if aut is None:
                self._responder(404, {"erro": "autorização inexistente"})
                return
            if aut["status"] != "CANCELADA":
                aut["status"] = "CANCELADA"
                estatisticas["cancelamentos"] += 1
        log(f"autorização {autorizacao_id} cancelada")
        self._responder(200, {"status": "CANCELADA", "autorizacaoId": autorizacao_id})

    def _capturar(self, autorizacao_id, corpo):
        with trava:
            aut = autorizacoes.get(autorizacao_id)
            if aut is None:
                self._responder(404, {"erro": "autorização inexistente"})
                return
            if aut["status"] == "APROVADA":
                aut["status"] = "CAPTURADA"
                aut["valorCapturado"] = corpo.get("valor")
                estatisticas["capturas"] += 1
        log(f"autorização {autorizacao_id} capturada: {corpo.get('valor')}")
        self._responder(200, {"status": "CAPTURADA", "autorizacaoId": autorizacao_id})


if __name__ == "__main__":
    log(f"iniciando na porta 8090 (latência={LATENCIA_MS} ms, taxa de falha={TAXA_FALHA})")
    ThreadingHTTPServer(("0.0.0.0", 8090), Handler).serve_forever()
