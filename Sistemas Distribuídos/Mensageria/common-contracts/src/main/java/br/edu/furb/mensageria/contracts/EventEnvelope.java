package br.edu.furb.mensageria.contracts;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record EventEnvelope(
        UUID eventId,
        String eventType,
        Instant occurredAt,
        String producer,
        String correlationId,
        Map<String, Object> payload) {
}
