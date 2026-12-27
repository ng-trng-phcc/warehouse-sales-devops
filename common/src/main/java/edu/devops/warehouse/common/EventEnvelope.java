package edu.devops.warehouse.common;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelope(
        UUID eventId,
        String eventType,
        String occurredAt,
        String correlationId,
        Object payload
) {
    public static EventEnvelope of(String eventType, Object payload, String correlationId) {
        return new EventEnvelope(UUID.randomUUID(), eventType, Instant.now().toString(), correlationId, payload);
    }
}
