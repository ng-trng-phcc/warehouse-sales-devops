package edu.devops.warehouse.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OutboxRelayTest {
    @Test
    void publishesPendingEventsAndMarksThemPublished() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        RabbitTemplate rabbit = mock(RabbitTemplate.class);
        when(jdbc.queryForList(anyString(), anyInt())).thenReturn(List.of(Map.of(
                "id", "e1", "event_type", "inventory.received.v1", "routing_key", "inventory.received.v1",
                "payload", "{\"eventId\":\"e1\"}", "correlation_id", "c1", "attempts", 0)));
        new OutboxRelay(jdbc, rabbit, new ObjectMapper()).relay();
        var processor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(rabbit).convertAndSend(eq(CommonMessagingConfig.EVENTS_EXCHANGE), eq("inventory.received.v1"),
                any(Object.class), processor.capture());
        Message message = new Message(new byte[0]);
        assertEquals("c1", processor.getValue().postProcessMessage(message)
                .getMessageProperties().getHeader(CorrelationFilter.MDC_KEY));
        verify(jdbc).update(contains("UPDATE outbox_events SET published_at"), eq("e1"));
    }

    @Test
    void failedPublicationRecordsBoundedRetryWithBackoff() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        RabbitTemplate rabbit = mock(RabbitTemplate.class);
        when(jdbc.queryForList(anyString(), anyInt())).thenReturn(List.of(Map.of(
                "id", "e2", "event_type", "x", "routing_key", "x",
                "payload", "{}", "correlation_id", "c1", "attempts", 1)));
        doThrow(new RuntimeException("broker down")).when(rabbit)
                .convertAndSend(anyString(), anyString(), any(Object.class), any(MessagePostProcessor.class));
        new OutboxRelay(jdbc, rabbit, new ObjectMapper()).relay();
        verify(jdbc).update(contains("next_attempt_at"), eq(2), anyLong(), anyString(), eq("e2"));
    }
}
