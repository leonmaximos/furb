"""
Valida mensagens REAIS (lidas das tabelas outbox dos 3 serviços) contra os JSON Schemas de contracts/.
Uso: scripts/validar-contratos.sh  (executa este arquivo num contêiner com a biblioteca jsonschema).
Entrada (stdin): um envelope JSON por linha.
"""
import json
import pathlib
import sys

from jsonschema import Draft202012Validator
from referencing import Registry, Resource

RAIZ = pathlib.Path(__file__).parent
BASE = "https://recarga-ev.local/contracts/"
recursos = []
for arquivo in RAIZ.rglob("*.schema.json"):
    esquema = json.loads(arquivo.read_text())
    recursos.append((esquema["$id"], Resource.from_contents(esquema)))
registro = Registry().with_resources(recursos)

contagem, erros = {}, 0
for linha in sys.stdin:
    if not linha.strip():
        continue
    msg = json.loads(linha)
    tipo = msg.get("type", "?")
    esquema = registro.contents(f"{BASE}mensagens/{tipo}.v1.schema.json")
    problemas = list(Draft202012Validator(esquema, registry=registro).iter_errors(msg))
    contagem[tipo] = contagem.get(tipo, 0) + 1
    for p in problemas:
        erros += 1
        print(f"INVÁLIDA {tipo} {msg.get('messageId')}: {p.message}")

for tipo, n in sorted(contagem.items()):
    print(f"  {tipo:22s} {n:4d} mensagem(ns) validada(s)")
print(f"total: {sum(contagem.values())} mensagens, {erros} erro(s)")
sys.exit(1 if erros or not contagem else 0)
