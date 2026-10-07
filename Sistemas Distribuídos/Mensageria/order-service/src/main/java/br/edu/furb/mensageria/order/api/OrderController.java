package br.edu.furb.mensageria.order.api;

import br.edu.furb.mensageria.contracts.EventEnvelope;
import br.edu.furb.mensageria.contracts.RabbitTopology;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/orders")
public class OrderController {
    private final RabbitTemplate rabbitTemplate;

    public OrderController(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @PostMapping
    public ResponseEntity<EventEnvelope> create(
            @RequestBody Map<String, Object> payload,
            @RequestHeader(value = "X-Event-Id", required = false) String requestedEventId) {
        UUID eventId = requestedEventId == null
                ? UUID.randomUUID()
                : UUID.fromString(requestedEventId);
        EventEnvelope event = new EventEnvelope(
                eventId,
                RabbitTopology.ORDER_CREATED,
                Instant.now(),
                "order-service",
                UUID.randomUUID().toString(),
                payload);
        CorrelationData correlationData = new CorrelationData(event.eventId().toString());
        rabbitTemplate.convertAndSend(RabbitTopology.EVENTS_EXCHANGE,
                RabbitTopology.ORDER_CREATED, event, correlationData);
        awaitPublisherConfirm(correlationData, event);
        System.out.printf("[order-service] order.created published eventId=%s correlationId=%s orderId=%s routingKey=%s%n",
                event.eventId(), event.correlationId(), payload.getOrDefault("orderId", "unknown"),
                RabbitTopology.ORDER_CREATED);
        return ResponseEntity.accepted().body(event);
    }

    private void awaitPublisherConfirm(CorrelationData correlationData, EventEnvelope event) {
        try {
            CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                System.err.printf("[order-service] publisher NACK eventId=%s reason=%s%n",
                        event.eventId(), confirm.getReason());
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "RabbitMQ did not confirm the event publication");
            }
            System.out.printf("[order-service] publication confirmed eventId=%s%n", event.eventId());
        } catch (TimeoutException exception) {
            System.err.printf("[order-service] publisher confirm timeout eventId=%s%n", event.eventId());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Timed out waiting for RabbitMQ publisher confirm", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Interrupted while waiting for RabbitMQ publisher confirm", exception);
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Could not confirm RabbitMQ publication", exception);
        }
    }
}
