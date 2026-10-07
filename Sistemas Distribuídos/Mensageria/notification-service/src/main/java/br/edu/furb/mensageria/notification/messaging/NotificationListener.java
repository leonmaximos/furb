package br.edu.furb.mensageria.notification.messaging;

import br.edu.furb.mensageria.contracts.EventEnvelope;
import br.edu.furb.mensageria.contracts.RabbitTopology;
import br.edu.furb.mensageria.notification.idempotency.ProcessedEventRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class NotificationListener {
    private final ObjectMapper objectMapper;
    private final ProcessedEventRegistry processedEventRegistry;

    public NotificationListener(ObjectMapper objectMapper, ProcessedEventRegistry processedEventRegistry) {
        this.objectMapper = objectMapper;
        this.processedEventRegistry = processedEventRegistry;
    }

    @RabbitListener(queues = RabbitTopology.NOTIFICATION_QUEUE)
    public void receive(Message message) throws Exception {
        EventEnvelope event = objectMapper.readValue(message.getBody(), EventEnvelope.class);
        Object orderId = event.payload().getOrDefault("orderId", "unknown");

        if (processedEventRegistry.hasProcessed(event.eventId())) {
            System.out.printf("[notification-service] duplicate event ignored eventId=%s eventType=%s orderId=%s%n",
                    event.eventId(), event.eventType(), orderId);
            return;
        }

        System.out.printf("[notification-service] notification simulated eventType=%s eventId=%s correlationId=%s orderId=%s%n",
                event.eventType(), event.eventId(), event.correlationId(), orderId);
        processedEventRegistry.markProcessed(event.eventId());
        System.out.printf("[notification-service] event marked as processed eventId=%s%n", event.eventId());
    }
}
