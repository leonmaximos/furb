"""Logs com correlationId/messageId (mesmo formato dos serviços Java)."""
import logging
import threading

_contexto = threading.local()


def definir_contexto(correlation_id="", message_id=""):
    _contexto.correlation_id = correlation_id
    _contexto.message_id = message_id


class _FiltroContexto(logging.Filter):
    def filter(self, registro):
        registro.correlation_id = getattr(_contexto, "correlation_id", "")
        registro.message_id = getattr(_contexto, "message_id", "")
        return True


def configurar(instancia):
    handler = logging.StreamHandler()
    handler.addFilter(_FiltroContexto())
    handler.setFormatter(logging.Formatter(
        f"%(asctime)s.%(msecs)03d %(levelname)-5s [{instancia}] [corr=%(correlation_id)s] "
        f"[msg=%(message_id)s] %(name)s - %(message)s", datefmt="%H:%M:%S"))
    logging.basicConfig(level=logging.INFO, handlers=[handler])
    logging.getLogger("botocore").setLevel(logging.WARNING)
