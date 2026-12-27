package edu.devops.warehouse.reportingservice;

import edu.devops.warehouse.common.EventEnvelope;
import edu.devops.warehouse.common.ExternalCalls;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Testcontainers
class ReportingIntegrationTest {
    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16.9-alpine");
    static JdbcTemplate jdbc;
    static ReportingService service;

    @BeforeAll
    static void setup() throws Exception {
        var ds = new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.execute(new String(new ClassPathResource("db/migration/V1__init.sql").getInputStream().readAllBytes()));
        ExternalCalls external = mock(ExternalCalls.class);
        when(external.get(contains("/api/inventory/balances"), eq(List.class)))
                .thenReturn(List.of(Map.of("product_id", 1, "location_id", 1, "quantity_on_hand", 5)));
        service = new ReportingService(jdbc, external, "http://inventory:8084");
    }

    @Test
    void duplicateEventsAreProcessedOnceAndReconciliationConsistent() {
        UUID eventId = UUID.randomUUID();
        EventEnvelope e = new EventEnvelope(eventId, "inventory.received.v1",
                java.time.Instant.now().toString(), "corr-report-1",
                Map.of("productId", 1, "locationId", 1, "warehouseId", 1, "supplierId", 1, "quantity", 5));
        service.onEvent(e);
        service.onEvent(e);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id = ?::uuid", Integer.class, eventId.toString()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM inventory_movements", Integer.class));
        assertEquals(5, jdbc.queryForObject("SELECT net_change FROM stock_summaries WHERE product_id=1 AND location_id=1", Integer.class));
        assertTrue((Boolean) service.reconcile().get("consistent"));
    }
    @Test
    void confirmedOrderIsRecordedWithTimestampAndDuplicateIsIgnored() {
        UUID orderId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        EventEnvelope event = new EventEnvelope(eventId, "sales.order.confirmed.v1",
                "2026-12-27T11:55:57Z", "corr-order-test",
                Map.of("orderId", orderId.toString(), "orderNumber", "ORDER-TEST",
                        "totalAmount", 30, "lineCount", 1));
        service.onEvent(event);
        service.onEvent(event);
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM sales_order_summaries WHERE order_id = ?::uuid",
                Integer.class, orderId.toString()));
        assertEquals(java.time.Instant.parse("2026-12-27T11:55:57Z"), jdbc.queryForObject(
                "SELECT confirmed_at FROM sales_order_summaries WHERE order_id = ?::uuid",
                java.sql.Timestamp.class, orderId.toString()).toInstant());
    }

}
