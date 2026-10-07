# Mensageria distribuída com RabbitMQ

Projeto acadêmico de Sistemas Distribuídos que demonstra uma arquitetura orientada a eventos para processamento assíncrono de pedidos. Não é um e-commerce completo: o foco está na comunicação entre serviços, no roteamento pelo RabbitMQ e no tratamento de falhas.

## 1. Visão geral

O `order-service` recebe um pedido e publica `order.created`. O `payment-service` simula o pagamento, o `inventory-service` simula a reserva de estoque e o `notification-service` simula uma notificação dos resultados.

A comunicação é assíncrona para permitir processamento independente, desacoplamento temporal, isolamento de falhas e escala de consumidores. O `order-service` responde `202 Accepted` quando o pedido foi aceito para processamento; isso não significa que pagamento e estoque já terminaram. Não existe transação distribuída entre essas etapas.

A infraestrutura utiliza RabbitMQ local em Docker Compose. O exchange principal é `events.exchange`, do tipo `topic`. As mensagens são roteadas para `payment.queue`, `inventory.queue` e `notification.queue`. Falhas definitivas do Payment são encaminhadas para `payment.dlq` por `events.dlx`.

## 2. Arquitetura

- `order-service`: produtor inicial e API `POST /orders`;
- `payment-service`: consome `order.created` e publica `payment.completed`;
- `inventory-service`: consome `order.created` e publica `inventory.reserved`;
- `notification-service`: consome eventos de resultado;
- RabbitMQ: exchanges, filas, bindings, confirmações, retry/DLQ e observabilidade.

O fluxo principal é:

```text
order.created
→ Payment → payment.completed
→ Inventory → inventory.reserved
→ Notification
```

![Arquitetura](docs/diagrams/architecture.png)

## 3. Tecnologias

- Java 21;
- Spring Boot;
- Spring AMQP;
- Spring Retry;
- RabbitMQ;
- Maven;
- Docker;
- Docker Compose;
- JSON/Jackson.

## 4. Como executar

### Pré-requisitos

Instalar Java 21, Maven, Docker e Docker Compose.

Portas locais:

| Porta | Uso |
|---:|---|
| `8080` | API do `order-service` |
| `5672` | AMQP do RabbitMQ |
| `15672` | RabbitMQ Management UI/API |

### Subir o ambiente

Na raiz do projeto:

```bash
mvn clean verify
docker compose config
docker compose up -d --build
docker compose ps
```

Os quatro serviços e o RabbitMQ devem aparecer em execução. O RabbitMQ deve estar `healthy`.

### Criar um pedido

```bash
curl -X POST http://localhost:8080/orders \
  -H 'Content-Type: application/json' \
  -d '{
    "orderId":"order-001",
    "customerId":"customer-001",
    "amount":100.0
  }'
```

A resposta esperada é `202 Accepted` com o envelope JSON do evento criado.

### Observar os serviços

```bash
docker compose logs -f
```

Ou consultar um serviço específico:

```bash
docker compose logs -f order-service
docker compose logs -f payment-service
docker compose logs -f inventory-service
docker compose logs -f notification-service
```

### RabbitMQ Management

Acesse:

```text
http://localhost:15672
```

Use o usuário administrativo `mensageria_admin`. A senha padrão local e as variáveis para alteração estão em `.env.example`.

## 5. Roteiro de testes para avaliação

### 5.1 Fluxo normal

**Objetivo:** verificar publicação, roteamento e processamento assíncrono completo.

**Como executar:** use o `curl` do fluxo normal acima.

**O que observar:**

- resposta `202 Accepted`;
- log `order.created published` no Order;
- processamento no Payment;
- processamento no Inventory;
- `payment.completed`;
- `inventory.reserved`;
- notificação no Notification;
- logs de `publication confirmed`.

**Resultado esperado:** as filas principais terminam com `messages=0` e `unacked=0`.

![Fluxo de sucesso](docs/diagrams/success-flow.png)

### 5.2 Retry transitório

**Objetivo:** observar retry e recuperação.

**Como executar:**

```bash
curl -X POST http://localhost:8080/orders \
  -H 'Content-Type: application/json' \
  -d '{
    "orderId":"retry-001",
    "customerId":"customer-retry",
    "amount":20.0,
    "paymentTransientFailure":true
  }'
```

**O que observar no Payment:**

```text
attempt=1 ... simulated temporary failure
attempt=2 ... simulated temporary failure
attempt=3 ... payment.completed published
```

**Resultado esperado:** o evento termina processado e não aparece em `payment.dlq`.

### 5.3 Falha permanente e DLQ

**Objetivo:** verificar o limite de tentativas e o dead-lettering.

**Como executar:**

```bash
curl -X POST http://localhost:8080/orders \
  -H 'Content-Type: application/json' \
  -d '{
    "orderId":"failure-001",
    "customerId":"customer-failure",
    "amount":30.0,
    "paymentFailure":true
  }'
```

**O que observar:**

- três tentativas no Payment;
- `RejectAndDontRequeueRecoverer` no log de falha definitiva;
- encaminhamento por `events.dlx`;
- mensagem em `payment.dlq`.

Na Management UI, consulte a fila `payment.dlq` e verifique a mensagem pronta para inspeção.

![Retry e DLQ](docs/diagrams/retry-dlq.png)

### 5.4 Idempotência

**Objetivo:** verificar que o mesmo evento não produz o efeito duas vezes.

O `order-service` aceita o header `X-Event-Id`. Publique duas vezes com o mesmo UUID:

```bash
EVENT_ID=44444444-4444-4444-4444-444444444444

curl -X POST http://localhost:8080/orders \
  -H "X-Event-Id: $EVENT_ID" \
  -H 'Content-Type: application/json' \
  -d '{"orderId":"idempotent-001","amount":40.0}'

curl -X POST http://localhost:8080/orders \
  -H "X-Event-Id: $EVENT_ID" \
  -H 'Content-Type: application/json' \
  -d '{"orderId":"idempotent-001","amount":40.0}'
```

**O que observar:** o primeiro processamento é marcado e o segundo gera `duplicate event ignored` nos consumidores.

A idempotência atual é local e in-memory: não sobrevive ao reinício e não é compartilhada entre réplicas.

### 5.5 Escalabilidade horizontal

**Objetivo:** verificar múltiplos consumers compartilhando uma fila.

```bash
docker compose up -d --scale payment-service=2 payment-service
docker compose ps
```

Envie vários pedidos normais e observe nos logs o hostname de cada instância do Payment. As mensagens devem ser distribuídas entre as duas instâncias conectadas à mesma `payment.queue`.

A verificação esperada na Management API é:

```text
payment.queue consumers=2
```

Depois do processamento, `messages=0` e `unacked=0`.

![Escalabilidade horizontal](docs/diagrams/scaling.png)

### 5.6 Redelivery

**Objetivo:** verificar a redelivery de uma mensagem interrompida antes do ACK.

A aplicação possui o campo de teste `processingDelayMs`:

```bash
curl -X POST http://localhost:8080/orders \
  -H 'Content-Type: application/json' \
  -d '{
    "orderId":"redelivery-001",
    "amount":50.0,
    "processingDelayMs":10000
  }'
```

Durante o atraso, interrompa o consumidor Payment. Com uma instância, o procedimento utilizado foi:

```bash
docker compose stop payment-service
```

Consulte `payment.queue` na Management UI e observe a mensagem `unacked`. Depois reinicie o serviço:

```bash
docker compose up -d payment-service
```

**Resultado esperado:** RabbitMQ redelivera a mensagem, o Payment conclui o processamento e a fila retorna a `unacked=0`.

![Redelivery](docs/diagrams/redelivery.png)

## 6. O que o projeto demonstra

![Topologia do RabbitMQ](docs/diagrams/rabbitmq-topology.png)

- comunicação assíncrona entre componentes distribuídos;
- produtor e consumidores independentes;
- Topic Exchange, filas, bindings e routing keys;
- mensagens JSON;
- publisher confirms e publisher returns;
- ACK automático após processamento bem-sucedido;
- retry com três tentativas e backoff;
- Dead Letter Queue;
- idempotência por `eventId`;
- escalabilidade horizontal;
- redelivery e tolerância a falhas;
- autenticação e autorização básicas no RabbitMQ;
- execução local reproduzível com Docker Compose.

![Configuração de segurança](docs/diagrams/security.png)

## 7. Limitações

- A idempotência é in-memory, local ao processo e não compartilhada entre réplicas.
- Não há banco de dados.
- Não existe garantia exactly-once.
- TLS não está ativo no ambiente local.
- Não há métricas formais de throughput ou latência.
- `payment.failed` e `inventory.rejected` possuem topologia preparada, mas não fluxo completo demonstrado.
- O retry é stateless e local ao listener.
- Não há transação distribuída entre pagamento e estoque.

## 8. Conclusão

O projeto demonstra, em uma implementação pequena, como RabbitMQ pode ser usado para publicar, rotear e consumir eventos entre serviços distribuídos. Também demonstra confirmação de publicação, ACK, retry, DLQ, idempotência, escalabilidade horizontal e redelivery, mantendo a execução local simples e reproduzível.
