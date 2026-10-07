package br.edu.furb.mensageria.payment.idempotency;

import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ProcessedEventRegistry {
    private final Set<UUID> processedEventIds = ConcurrentHashMap.newKeySet();

    public boolean hasProcessed(UUID eventId) {
        return processedEventIds.contains(eventId);
    }

    public void markProcessed(UUID eventId) {
        processedEventIds.add(eventId);
    }
}
