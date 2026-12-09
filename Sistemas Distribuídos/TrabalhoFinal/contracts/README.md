# Contratos das mensagens

Formato: **JSON Schema (draft 2020-12)**.

- `envelope.schema.json`: envelope obrigatório de **todas** as mensagens
  (`messageId`, `correlationId`, `type`, `version`, `occurredAt`, `payload`).
- `mensagens/<Tipo>.v1.schema.json`: payload de cada tipo de mensagem, versão 1.

| Tipo | Categoria | Produtor | Consumidor(es) | Canal |
|------|-----------|----------|----------------|-------|
| ReservarCarregador | comando | Recargas | Estações | fila `estacoes-entrada` |
| LiberarReserva | comando (compensação) | Recargas | Estações | fila `estacoes-entrada` |
| AutorizarPagamento | comando | Recargas | Pagamentos | fila `pagamentos-entrada` |
| CancelarAutorizacao | comando (compensação) | Recargas | Pagamentos | fila `pagamentos-entrada` |
| **RecargaFinalizada** | **evento (2 consumidores)** | Recargas | **Estações e Pagamentos** | tópico SNS `recargas-eventos` |
| CarregadorReservado | resposta | Estações | Recargas | fila `recargas-entrada` |
| ReservaRecusada | resposta | Estações | Recargas | fila `recargas-entrada` |
| ReservaLiberada | resposta | Estações | Recargas | fila `recargas-entrada` |
| PagamentoAutorizado | resposta | Pagamentos | Recargas | fila `recargas-entrada` |
| PagamentoRecusado | resposta | Pagamentos | Recargas | fila `recargas-entrada` |
| AutorizacaoCancelada | resposta | Pagamentos | Recargas | fila `recargas-entrada` |
| PagamentoCapturado | resposta | Pagamentos | Recargas | fila `recargas-entrada` |

## Versionamento

- O campo `version` é obrigatório. Os consumidores aceitam somente `version = 1`; outra versão é
  tratada como mensagem inválida e vai para a DLQ.
- Campos desconhecidos no payload são ignorados, então adicionar campos opcionais não exige nova versão.
- Mudança incompatível (remover/renomear campo) exige um novo schema `v2`.
