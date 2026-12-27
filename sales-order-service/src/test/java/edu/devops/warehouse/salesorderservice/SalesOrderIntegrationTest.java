package edu.devops.warehouse.salesorderservice;

import edu.devops.warehouse.common.ApiErrors;
import edu.devops.warehouse.common.ExternalCalls;
import edu.devops.warehouse.common.OutboxRelay;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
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
class SalesOrderIntegrationTest {
    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16.9-alpine");
    static JdbcTemplate jdbc;
    static TransactionTemplate tx;
    static SalesOrderService service;
    static ExternalCalls external;

    @BeforeAll
    static void setup() throws Exception {
        var ds = new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.execute(new String(new ClassPathResource("db/migration/V1__init.sql").getInputStream().readAllBytes()));
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        external = mock(ExternalCalls.class);
        service = new SalesOrderService(jdbc, external, new OutboxRelay(jdbc, mock(org.springframework.amqp.rabbit.core.RabbitTemplate.class),
                new com.fasterxml.jackson.databind.ObjectMapper()),
                "http://product:8081", "http://warehouse:8083", "http://inventory:8084");
    }

    @BeforeEach
    void clean() {
        jdbc.update("TRUNCATE sales_order_lines, sales_orders, outbox_events CASCADE");
        reset(external);
    }

    private String seedOrder(String number) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO sales_orders (id, order_number, status, total_amount) VALUES (?::uuid, ?, 'DRAFT', 100)", id, number);
        jdbc.update("INSERT INTO sales_order_lines (id, order_id, product_id, location_id, quantity, unit_price) VALUES (?::uuid, ?::uuid, 1, 1, 2, 50)",
                UUID.randomUUID().toString(), id);
        return id;
    }

    @Test
    void confirmationCallsInventoryDeductionAndPublishesEvent() {
        String id = seedOrder("SO-1");
        when(external.post(contains("/sales-deductions"), any(), eq(Map.class)))
                .thenReturn(Map.of("orderId", id, "status", "DEDUCTED"));
        Map<String, Object> result = service.confirmOrder(id);
        assertEquals("CONFIRMED", result.get("status"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type='sales.order.confirmed.v1'", Integer.class));
        // Idempotent second confirmation
        assertEquals("CONFIRMED", service.confirmOrder(id).get("status"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class));
    }

    @Test
    void insufficientStockMarksOrderFailed() {
        String id = seedOrder("SO-2");
        when(external.post(contains("/sales-deductions"), any(), eq(Map.class)))
                .thenThrow(HttpClientErrorException.create(org.springframework.http.HttpStatus.CONFLICT,
                        "Conflict", null, "{\"message\":\"Insufficient stock\"}".getBytes(), null));
        assertThrows(ApiErrors.Conflict.class, () -> service.confirmOrder(id));
        assertEquals("FAILED", jdbc.queryForObject("SELECT status FROM sales_orders WHERE id=?::uuid", String.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class));
    }
}
