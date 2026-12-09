# Recarga EV — Sistemas Distribuídos

Trabalho final da disciplina de Sistemas Distribuídos (FURB).

Sistema de gerenciamento de recarga e distribuição de energia para veículos elétricos. O usuário
solicita uma recarga em uma estação, o sistema reserva um carregador, distribui a potência disponível
da estação entre os veículos, pré-autoriza o pagamento e, ao final, cobra a energia consumida e gera
um comprovante.

## Arquitetura

| Serviço | Linguagem | Responsabilidade |
|---|---|---|
| **Recargas** | Java 21 / Spring Boot | API HTTP, interface web e orquestração da Saga |
| **Estações** | Java 21 / Spring Boot | Reserva de carregadores e distribuição de potência (2 réplicas) |
| **Pagamentos** | Python 3.12 | Autorização, cancelamento e captura junto ao gateway |
| gateway-pagamentos | Python | Gateway externo simulado, com latência e taxa de falha configuráveis |

A comunicação entre os serviços é assíncrona, via **SQS** (comandos e respostas) e **SNS** (evento
`RecargaFinalizada`, entregue a Estações e Pagamentos). Cada serviço tem seu próprio banco **RDS
PostgreSQL**, e os comprovantes são gravados no **S3**. Toda a infraestrutura AWS é emulada localmente
pelo MiniStack.

Principais mecanismos:

- **Saga orquestrada** com compensações (`LiberarReserva`, `CancelarAutorizacao`) e prazo por etapa;
- **Transactional Outbox** para publicar mensagens sem perda;
- **Consumidor idempotente** (`mensagem_processada`), já que a entrega é at-least-once;
- **Controle de concorrência** com `SELECT ... FOR UPDATE` e constraints no banco;
- **Retry com backoff, DLQ** e reconexão automática ao broker.

Os contratos das mensagens (JSON Schema) estão em [`contracts/`](contracts/).

## Como executar

Pré-requisitos: Docker com Docker Compose, AWS CLI v2, `curl`, `jq` e Python 3 (usados pelos scripts).

```bash
./scripts/start.sh     # build e sobe todo o ambiente
./scripts/reset.sh     # volta ao estado inicial
./scripts/stop.sh      # para os contêineres
./scripts/destruir.sh  # remove contêineres e volumes
```

Endereços:

- Interface web: http://localhost:8080 (monitoramento em `/#monitoramento`)
- API: `POST /api/recargas` e `GET /api/recargas/{id}`
- Gateway simulado: http://localhost:8090/estatisticas

Para acessar os bancos: `./scripts/db-recargas.sh`, `./scripts/db-estacoes.sh`, `./scripts/db-pagamentos.sh`.

## Cenários de falha

Cada script reinicia o ambiente, provoca a falha e verifica o resultado (`./scripts/test-all.sh` roda todos).

| Cenário | Script |
|---|---|
| F1 — Falha no pagamento e compensação | `test-f1-compensacao.sh` |
| F2 — Serviço morre no meio do processamento | `test-f2-crash-consumidor.sh` |
| F3 — Mensagem duplicada | `test-f3-mensagem-duplicada.sh` |
| F4 — Mensagem venenosa (DLQ) | `test-f4-dlq.sh` |
| F5 — Concorrência (100 pedidos, 10 vagas) | `test-f5-concorrencia.sh` |
| F6 — Broker indisponível | `test-f6-broker-indisponivel.sh` |
| F7 — Resposta tardia | `test-f7-resposta-tardia.sh` |
| F8 — Escala horizontal (3 réplicas) | `test-f8-escalabilidade.sh` |

## Estrutura

```
contracts/   schemas das mensagens
infra/       provisionamento de filas, tópico, bucket e bancos
scripts/     inicialização, reset e cenários de teste
servicos/    código dos serviços
```
