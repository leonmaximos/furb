"""Testes unitários das regras sem infraestrutura: python -m unittest discover -s tests"""
import json
import unittest
from decimal import Decimal

from app import gateway
from app.mensageria import MensagemInvalida, ler_envelope
from app.pagamentos import validar


def envelope(tipo="AutorizarPagamento", payload=None, **extra):
    env = {"messageId": "m1", "correlationId": "c1", "type": tipo, "version": 1,
           "occurredAt": "2026-11-24T10:00:00Z",
           "payload": payload if payload is not None else {"operacaoId": "op1", "clienteId": "cli", "valor": 10}}
    env.update(extra)
    return env


class EnvelopeTest(unittest.TestCase):
    def test_json_malformado_eh_invalido(self):
        with self.assertRaises(MensagemInvalida):
            ler_envelope("{isso não é json")

    def test_campo_obrigatorio_ausente_eh_invalido(self):
        env = envelope()
        del env["messageId"]
        with self.assertRaises(MensagemInvalida):
            ler_envelope(json.dumps(env))

    def test_envelope_valido(self):
        self.assertEqual(ler_envelope(json.dumps(envelope()))["type"], "AutorizarPagamento")


class ValidacaoPayloadTest(unittest.TestCase):
    def test_valor_monetario_usa_decimal(self):
        dados = validar(envelope(payload={"operacaoId": "op", "clienteId": "c", "valor": "27.155"}))
        self.assertIsInstance(dados["valor"], Decimal)

    def test_valor_negativo_eh_invalido(self):
        with self.assertRaises(MensagemInvalida):
            validar(envelope(payload={"operacaoId": "op", "clienteId": "c", "valor": -1}))

    def test_tipo_desconhecido_eh_invalido(self):
        with self.assertRaises(MensagemInvalida):
            validar(envelope(tipo="Inexistente"))

    def test_versao_desconhecida_eh_invalida(self):
        with self.assertRaises(MensagemInvalida):
            validar(envelope(version=2))


class RetryTest(unittest.TestCase):
    def test_retry_limitado_com_backoff_exponencial(self):
        esperas, chamadas = [], []

        def sempre_falha():
            chamadas.append(1)
            raise gateway.FalhaTransitoria("503")

        with self.assertRaises(gateway.FalhaTransitoria):
            gateway.com_retry(sempre_falha, "teste", max_tentativas=3, backoff_inicial=0.5, dormir=esperas.append)
        self.assertEqual(len(chamadas), 3)
        self.assertEqual(esperas, [0.5, 1.0])

    def test_sucesso_apos_falha_transitoria(self):
        respostas = iter([gateway.FalhaTransitoria("503"), "ok"])

        def operacao():
            r = next(respostas)
            if isinstance(r, Exception):
                raise r
            return r

        self.assertEqual(gateway.com_retry(operacao, "teste", max_tentativas=3, backoff_inicial=0,
                                           dormir=lambda s: None), ("ok", 2))


if __name__ == "__main__":
    unittest.main()
