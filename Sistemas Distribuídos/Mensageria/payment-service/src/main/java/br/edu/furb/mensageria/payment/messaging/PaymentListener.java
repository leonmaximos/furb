package br.edu.furb.mensageria.payment.messaging;

import br.edu.furb.mensageria.contracts.EventEnvelope;
import br.edu.furb.mensageria.contracts.RabbitTopology;
import br.edu.furb.mensageria.payment.idempotency.ProcessedEventRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.retry.support.RetrySynchronizationManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class PaymentListener {
    private final ObjectMapper objectMapper;
    private final RabbitTemplate rabbitTemplate;
    private final ProcessedEventRegistry processedEventRegistry;
    private final String instanceId;

    public PaymentListener(ObjectMapper objectMapper, RabbitTemplate rabbitTemplate,
                           ProcessedEventRegistry processedEventRegistry,
                           @Value("${app.instance-id:unknown}") String instanceId) {
        this.objectMapper = objectMapper;
        this.rabbitTemplate = rabbitTemplate;
        this.processedEventRegistry = processedEventRegistry;
        this.instanceId = instanceId;
    }

    @RabbitListener(queues = RabbitTopology.PAYMENT_QUEUE)
    public void receive(Message message) throws Exception {
        EventEnvelope orderCreated = objectMapper.readValue(message.getBody(), EventEnvelope.class);
        Object orderId = orderCreated.payload().getOrDefault("orderId", "unknown");

        if (processedEventRegistry.hasProcessed(orderCreated.eventId())) {
            System.out.printf("[payment-service][instance=%s] duplicate event ignored eventId=%s orderId=%s%n",
                    instanceId, orderCreated.eventId(), orderId);
            return;
        }

        int attempt = RetrySynchronizationManager.getContext() == null
                ? 1
                : RetrySynchronizationManager.getContext().getRetryCount() + 1;

        System.out.printf("[payment-service][instance=%s] attempt=%d processing order.created eventId=%s orderId=%s%n",
                instanceId, attempt, orderCreated.eventId(), orderId);

        delayIfRequested(orderCreated);

        if (shouldFail(orderCreated)) {
            System.out.printf("[payment-service][instance=%s] attempt=%d simulated processing failure eventId=%s orderId=%s%n",
                    instanceId, attempt, orderCreated.eventId(), orderId);
            throw new IllegalStateException("Simulated payment processing failure");
        }

        if (shouldFailTemporarily(orderCreated, attempt)) {
            System.out.printf("[payment-service][instance=%s] attempt=%d simulated temporary failure eventId=%s orderId=%s%n",
                    instanceId, attempt, orderCreated.eventId(), orderId);
            throw new IllegalStateException("Simulated temporary payment failure");
        }

        Map<String, Object> result = new HashMap<>();
        result.put("orderId", orderId);
        result.put("status", "COMPLETED");
        result.put("amount", orderCreated.payload().get("amount"));

        EventEnvelope paymentCompleted = new EventEnvelope(
                UUID.randomUUID(),
                RabbitTopology.PAYMENT_COMPLETED,
                Instant.now(),
                "payment-service",
                orderCreated.correlationId(),
                result);
        CorrelationData correlationData = new CorrelationData(paymentCompleted.eventId().toString());
        rabbitTemplate.convertAndSend(RabbitTopology.EVENTS_EXCHANGE,
                RabbitTopology.PAYMENT_COMPLETED, paymentCompleted, correlationData);
        awaitPublisherConfirm(correlationData, paymentCompleted);

        System.out.printf("[payment-service][instance=%s] payment.completed published eventId=%s correlationId=%s orderId=%s%n",
                instanceId, paymentCompleted.eventId(), paymentCompleted.correlationId(), orderId);
        processedEventRegistry.markProcessed(orderCreated.eventId());
        System.out.printf("[payment-service][instance=%s] event marked as processed eventId=%s%n",
                instanceId, orderCreated.eventId());
    }

    private boolean shouldFail(EventEnvelope event) {
        if (Boolean.TRUE.equals(event.payload().get("paymentFailure"))) {
            return true;
        }
        Object simulation = event.payload().get("simulation");
        if (simulation instanceof Map<?, ?> simulationMap) {
            return "PERMANENT_FAILURE".equals(simulationMap.get("payment"));
        }
        return false;
    }

    private boolean shouldFailTemporarily(EventEnvelope event, int attempt) {
        return Boolean.TRUE.equals(event.payload().get("paymentTransientFailure")) && attempt < 3;
    }

    private void delayIfRequested(EventEnvelope event) throws InterruptedException {
        Object delay = event.payload().get("processingDelayMs");
        if (delay instanceof Number delayNumber && delayNumber.longValue() > 0) {
            Thread.sleep(delayNumber.longValue());
        }
    }

    private void awaitPublisherConfirm(CorrelationData correlationData, EventEnvelope event)
            throws Exception {
        CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
        if (!confirm.isAck()) {
            throw new IllegalStateException("RabbitMQ publisher NACK: " + confirm.getReason());
        }
        System.out.printf("[payment-service][instance=%s] publication confirmed eventId=%s%n",
                instanceId, event.eventId());
    }
}
