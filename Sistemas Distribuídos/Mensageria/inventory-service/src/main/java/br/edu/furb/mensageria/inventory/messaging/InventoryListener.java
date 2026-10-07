package br.edu.furb.mensageria.inventory.messaging;

import br.edu.furb.mensageria.contracts.EventEnvelope;
import br.edu.furb.mensageria.contracts.RabbitTopology;
import br.edu.furb.mensageria.inventory.idempotency.ProcessedEventRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class InventoryListener {
    private final ObjectMapper objectMapper;
    private final RabbitTemplate rabbitTemplate;
    private final ProcessedEventRegistry processedEventRegistry;

    public InventoryListener(ObjectMapper objectMapper, RabbitTemplate rabbitTemplate,
                             ProcessedEventRegistry processedEventRegistry) {
        this.objectMapper = objectMapper;
        this.rabbitTemplate = rabbitTemplate;
        this.processedEventRegistry = processedEventRegistry;
    }

    @RabbitListener(queues = RabbitTopology.INVENTORY_QUEUE)
    public void receive(Message message) throws Exception {
        EventEnvelope orderCreated = objectMapper.readValue(message.getBody(), EventEnvelope.class);
        Object orderId = orderCreated.payload().getOrDefault("orderId", "unknown");

        if (processedEventRegistry.hasProcessed(orderCreated.eventId())) {
            System.out.printf("[inventory-service] duplicate event ignored eventId=%s orderId=%s%n",
                    orderCreated.eventId(), orderId);
            return;
        }

        System.out.printf("[inventory-service] processing order.created eventId=%s orderId=%s%n",
                orderCreated.eventId(), orderId);

        Map<String, Object> result = new HashMap<>();
        result.put("orderId", orderId);
        result.put("status", "RESERVED");

        EventEnvelope inventoryReserved = new EventEnvelope(
                UUID.randomUUID(),
                RabbitTopology.INVENTORY_RESERVED,
                Instant.now(),
                "inventory-service",
                orderCreated.correlationId(),
                result);
        CorrelationData correlationData = new CorrelationData(inventoryReserved.eventId().toString());
        rabbitTemplate.convertAndSend(RabbitTopology.EVENTS_EXCHANGE,
                RabbitTopology.INVENTORY_RESERVED, inventoryReserved, correlationData);
        awaitPublisherConfirm(correlationData, inventoryReserved);

        System.out.printf("[inventory-service] inventory.reserved published eventId=%s correlationId=%s orderId=%s%n",
                inventoryReserved.eventId(), inventoryReserved.correlationId(), orderId);
        processedEventRegistry.markProcessed(orderCreated.eventId());
        System.out.printf("[inventory-service] event marked as processed eventId=%s%n", orderCreated.eventId());
    }

    private void awaitPublisherConfirm(CorrelationData correlationData, EventEnvelope event)
            throws Exception {
        CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
        if (!confirm.isAck()) {
            throw new IllegalStateException("RabbitMQ publisher NACK: " + confirm.getReason());
        }
        System.out.printf("[inventory-service] publication confirmed eventId=%s%n", event.eventId());
    }
}
