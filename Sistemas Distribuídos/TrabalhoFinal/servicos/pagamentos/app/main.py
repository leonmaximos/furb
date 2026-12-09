"""Ponto de entrada do microsserviço Pagamentos (Python)."""
import logging

from . import api, config, db, logs
from .mensageria import ConsumidorSqs, PublicadorOutbox
from .pagamentos import processar


def main():
    logs.configurar(config.INSTANCIA)
    log = logging.getLogger("main")
    log.info("Iniciando serviço Pagamentos (gateway=%s, timeout=%ss, tentativas=%d)",
             config.GATEWAY_URL, config.GATEWAY_TIMEOUT_SEGUNDOS, config.GATEWAY_MAX_TENTATIVAS)
    db.inicializar()
    api.iniciar()
    PublicadorOutbox().start()
    ConsumidorSqs(processar).executar()


if __name__ == "__main__":
    main()
