package edu.devops.warehouse.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reliable event publication: rows written in the same local transaction as business state. */
@Component
@ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true")
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int MAX_ATTEMPTS = 5;

    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;

    public OutboxRelay(JdbcTemplate jdbc, RabbitTemplate rabbit, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.mapper = mapper;
    }

    public UUID publish(JdbcTemplate txJdbc, String aggregateType, String aggregateId,
                        String eventType, String routingKey, Object payload, String correlationId) {
        EventEnvelope envelope = EventEnvelope.of(eventType, payload, correlationId);
        UUID id = envelope.eventId();
        try {
            txJdbc.update("""
                    INSERT INTO outbox_events (id, aggregate_type, aggregate_id, event_type, routing_key,
                        payload, correlation_id, created_at, attempts, next_attempt_at)
                    VALUES (?::uuid, ?, ?, ?, ?, ?::jsonb, ?, now(), 0, now())
                    """, id.toString(), aggregateType, aggregateId, eventType, routingKey,
                    mapper.writeValueAsString(envelope), correlationId);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to write outbox event", ex);
        }
        return id;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-ms:1000}")
    public void relay() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, event_type, routing_key, payload::text AS payload, correlation_id, attempts
                FROM outbox_events
                WHERE published_at IS NULL AND attempts < ? AND next_attempt_at <= now()
                ORDER BY created_at LIMIT 50
                """, MAX_ATTEMPTS);
        for (Map<String, Object> row : rows) {
            String id = row.get("id").toString();
            try {
                Object event = mapper.readValue(row.get("payload").toString(), Map.class);
                rabbit.convertAndSend(CommonMessagingConfig.EVENTS_EXCHANGE,
                        row.get("routing_key").toString(), event, message -> {
                            Object correlationId = row.get("correlation_id");
                            if (correlationId != null) {
                                message.getMessageProperties().setHeader(CorrelationFilter.MDC_KEY, correlationId.toString());
                            }
                            return message;
                        });
                jdbc.update("UPDATE outbox_events SET published_at = now(), attempts = attempts + 1 WHERE id = ?::uuid", id);
            } catch (Exception ex) {
                int attempts = ((Number) row.get("attempts")).intValue() + 1;
                long backoffSeconds = Math.min(60, (long) Math.pow(2, attempts));
                jdbc.update("""
                        UPDATE outbox_events SET attempts = ?, next_attempt_at = now() + (? * interval '1 second'),
                        last_error = ? WHERE id = ?::uuid
                        """, attempts, backoffSeconds, ex.getMessage().substring(0, Math.min(400, ex.getMessage().length())), id);
                log.warn("Outbox publish attempt {} failed for {} ({})", attempts, id, row.get("event_type"));
            }
        }
    }

    public Map<String, Object> status() {
        return jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE published_at IS NULL AND attempts < 5) AS pending,
                       count(*) FILTER (WHERE published_at IS NULL AND attempts >= 5) AS failed,
                       count(*) FILTER (WHERE published_at IS NOT NULL) AS published
                FROM outbox_events
                """);
    }
}
