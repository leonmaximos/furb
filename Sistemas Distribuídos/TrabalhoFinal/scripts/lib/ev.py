#!/usr/bin/env python3
"""
Cliente da API de Recargas usado pelos scripts (somente biblioteca padrão do Python).

  ev.py solicitar --estacao 3 --conector TIPO2 [--n 100] [--potencia 22] [--energia 10]
        -> imprime um id por linha (stdout) e o resumo dos códigos HTTP (stderr)
  ev.py aguardar ARQUIVO_IDS --timeout 90 [--ate CONFIRMADA,RECUSADA,...]
        -> espera todos os ids atingirem um dos status e imprime o JSON {status: quantidade}
  ev.py status ID          -> imprime o status
  ev.py acao ID iniciar|finalizar|cancelar
  ev.py recarga ID         -> imprime o JSON completo
"""
import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from collections import Counter
from concurrent.futures import ThreadPoolExecutor

API = os.environ.get("API", "http://localhost:8080")
FINAIS = {"CONCLUIDA", "RECUSADA", "CANCELADA", "EXPIRADA"}


def requisicao(metodo, caminho, corpo=None, timeout=15):
    dados = json.dumps(corpo).encode() if corpo is not None else None
    req = urllib.request.Request(API + caminho, data=dados, method=metodo,
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read() or b"null")
    except urllib.error.HTTPError as erro:
        return erro.code, json.loads(erro.read() or b"null")


def solicitar(args):
    corpo = {"clienteId": args.cliente, "estacaoId": args.estacao, "tipoConector": args.conector,
             "potenciaMaximaVeiculoKw": args.potencia, "energiaSolicitadaKwh": args.energia}

    def uma(i):
        try:
            return requisicao("POST", "/api/recargas", {**corpo, "clienteId": f"{args.cliente}-{i}"})
        except Exception as erro:
            return 0, {"erro": str(erro)}

    with ThreadPoolExecutor(max_workers=args.concorrencia) as pool:
        resultados = list(pool.map(uma, range(args.n)))
    codigos = Counter(status for status, _ in resultados)
    for status, resp in resultados:
        if status == 202:
            print(resp["id"])
    print(f"respostas HTTP: {dict(codigos)}", file=sys.stderr)
    return 0 if codigos.get(202, 0) == args.n else 1


def aguardar(args):
    ids = [linha.strip() for linha in open(args.arquivo) if linha.strip()]
    alvo = set(args.ate.split(",")) if args.ate else FINAIS
    limite = time.time() + args.timeout
    status = {}
    while time.time() < limite:
        pendentes = [i for i in ids if status.get(i) not in alvo]
        if not pendentes:
            break
        with ThreadPoolExecutor(max_workers=20) as pool:
            for i, (codigo, corpo) in zip(pendentes, pool.map(lambda x: requisicao("GET", f"/api/recargas/{x}"), pendentes)):
                if codigo == 200:
                    status[i] = corpo["status"]
        time.sleep(1)
    contagem = Counter(status.get(i, "SEM_RESPOSTA") for i in ids)
    print(json.dumps(dict(contagem), sort_keys=True))
    return 0 if all(status.get(i) in alvo for i in ids) else 1


def main():
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("solicitar")
    s.add_argument("--estacao", type=int, default=1)
    s.add_argument("--conector", default="CCS2")
    s.add_argument("--potencia", type=float, default=100)
    s.add_argument("--energia", type=float, default=30)
    s.add_argument("--cliente", default="cliente-teste")
    s.add_argument("--n", type=int, default=1)
    s.add_argument("--concorrencia", type=int, default=100)
    a = sub.add_parser("aguardar")
    a.add_argument("arquivo")
    a.add_argument("--timeout", type=float, default=90)
    a.add_argument("--ate", default="")
    st = sub.add_parser("status")
    st.add_argument("id")
    r = sub.add_parser("recarga")
    r.add_argument("id")
    ac = sub.add_parser("acao")
    ac.add_argument("id")
    ac.add_argument("acao", choices=["iniciar", "finalizar", "cancelar"])
    args = p.parse_args()

    if args.cmd == "solicitar":
        return solicitar(args)
    if args.cmd == "aguardar":
        return aguardar(args)
    if args.cmd == "status":
        codigo, corpo = requisicao("GET", f"/api/recargas/{args.id}")
        print(corpo["status"] if codigo == 200 else f"HTTP_{codigo}")
        return 0
    if args.cmd == "recarga":
        print(json.dumps(requisicao("GET", f"/api/recargas/{args.id}")[1], indent=2, ensure_ascii=False))
        return 0
    if args.cmd == "acao":
        codigo, corpo = requisicao("POST", f"/api/recargas/{args.id}/{args.acao}")
        print(f"HTTP {codigo}: {corpo.get('status') if isinstance(corpo, dict) else corpo}")
        return 0 if codigo in (200, 202) else 1


if __name__ == "__main__":
    sys.exit(main())
