"""Configuração por variáveis de ambiente (nada fixo no código)."""
import os
import socket

AWS_ENDPOINT_URL = os.environ.get("AWS_ENDPOINT_URL", "http://localhost:4566")
AWS_REGION = os.environ.get("AWS_REGION", "us-east-1")

DB_INSTANCE_ID = os.environ.get("DB_INSTANCE_ID", "pagamentos-db")
DB_NAME = os.environ.get("DB_NAME", "pagamentos")
DB_USER = os.environ.get("DB_USER", "pagamentos")
DB_PASSWORD = os.environ.get("DB_PASSWORD", "pagamentos123")

FILA_ENTRADA_URL = os.environ.get("FILA_PAGAMENTOS_URL", "")
FILA_RECARGAS_URL = os.environ.get("FILA_RECARGAS_URL", "")
CONSUMIDOR_LOTE = int(os.environ.get("CONSUMIDOR_LOTE", "10"))

GATEWAY_URL = os.environ.get("GATEWAY_URL", "http://localhost:8090")
GATEWAY_TIMEOUT_SEGUNDOS = float(os.environ.get("GATEWAY_TIMEOUT_SEGUNDOS", "60"))
GATEWAY_MAX_TENTATIVAS = int(os.environ.get("GATEWAY_MAX_TENTATIVAS", "3"))
GATEWAY_BACKOFF_INICIAL_SEGUNDOS = float(os.environ.get("GATEWAY_BACKOFF_INICIAL_SEGUNDOS", "0.5"))

INSTANCIA = os.environ.get("HOSTNAME", socket.gethostname())
