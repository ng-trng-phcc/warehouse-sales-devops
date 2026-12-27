package edu.devops.warehouse.inventoryservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.devops.warehouse.common.ExternalCalls;
import edu.devops.warehouse.common.OutboxRelay;
import org.junit.jupiter.api.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Testcontainers
class InventoryIntegrationTest {
    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16.9-alpine");

    static JdbcTemplate jdbc;
    static TransactionTemplate tx;
    static InventoryService service;
    static ExternalCalls external;
    static OutboxRelay outbox;

    @BeforeAll
    static void setup() throws Exception {
        var ds = new org.springframework.jdbc.datasource.DriverManagerDataSource(
                pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.execute(new String(new ClassPathResource("db/migration/V1__init.sql").getInputStream().readAllBytes()));
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        external = mock(ExternalCalls.class);
        when(external.get(contains("/capacity"), eq(Map.class))).thenReturn(
                Map.of("id", 1, "code", "A-01", "warehouseId", 1, "capacityUnits", 10));
        outbox = new OutboxRelay(jdbc, mock(RabbitTemplate.class), new ObjectMapper());
        service = new InventoryService(jdbc, external, outbox, new ObjectMapper(), "http://warehouse:8083");
    }

    @BeforeEach
    void clean() {
        jdbc.update("TRUNCATE inventory_transactions, sales_deductions, adjustments, stock_issue_lines, stock_issues, goods_receipt_lines, goods_receipts, stock_balances, outbox_events CASCADE");
        reset(external);
        when(external.get(contains("/capacity"), eq(Map.class))).thenReturn(
                Map.of("id", 1, "code", "A-01", "warehouseId", 1, "capacityUnits", 10));
    }

    private int balance(long product, long location) {
        return jdbc.queryForList("SELECT quantity_on_hand FROM stock_balances WHERE product_id=? AND location_id=?",
                Integer.class, product, location).stream().findFirst().orElse(0);
    }

    @Test
    void receiptConfirmationIncreasesInventoryOnceAndIsIdempotent() {
        String id = tx.execute(status -> service.createReceipt(new InventoryService.ReceiptInput(
                "GR-TEST-1", 1L, 1L, null,
                List.of(new InventoryService.LineInput(1L, 6, new BigDecimal("950.00"))), "idem-gr-1"))
                .get("id").toString());
        tx.executeWithoutResult(s -> service.confirmReceipt(id));
        tx.executeWithoutResult(s -> service.confirmReceipt(id));
        assertEquals(6, balance(1, 1));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM inventory_transactions", Integer.class));
        assertEquals("CONFIRMED", jdbc.queryForObject("SELECT status FROM goods_receipts WHERE id=?::uuid", String.class, id));
        assertTrue(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type='inventory.received.v1'", Integer.class) >= 1);
    }

    @Test
    void duplicateReceiptCreationIsIdempotent() {
        var input = new InventoryService.ReceiptInput("GR-TEST-2", 1L, 1L, null,
                List.of(new InventoryService.LineInput(2L, 2, BigDecimal.ONE)), "idem-gr-2");
        String a = tx.execute(s -> service.createReceipt(input)).get("id").toString();
        String b = tx.execute(s -> service.createReceipt(input)).get("id").toString();
        assertEquals(a, b);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM goods_receipts", Integer.class));
    }

    @Test
    void negativeStockAndCapacityAreRejected() {
        assertThrows(edu.devops.warehouse.common.ApiErrors.Conflict.class, () -> tx.executeWithoutResult(s ->
                service.createIssue(new InventoryService.IssueInput("ISS-1", 1L,
                        List.of(new InventoryService.LineInput(1L, 1, null)), "idem-iss-1", "test"))));
        assertEquals(0, balance(1, 1));
        String rid = tx.execute(s -> service.createReceipt(new InventoryService.ReceiptInput(
                "GR-CAP", 1L, 1L, null, List.of(new InventoryService.LineInput(1L, 11, BigDecimal.ONE)), "idem-cap"))
                .get("id").toString());
        assertThrows(edu.devops.warehouse.common.ApiErrors.Conflict.class, () -> tx.executeWithoutResult(s -> service.confirmReceipt(rid)));
        assertEquals(0, balance(1, 1));
    }

    @Test
    void confirmedTransactionsAreImmutableAndReversalCreatesNewTransaction() {
        String rid = tx.execute(s -> service.createReceipt(new InventoryService.ReceiptInput(
                "GR-REV", 1L, 1L, null, List.of(new InventoryService.LineInput(3L, 4, BigDecimal.ONE)), "idem-rev"))
                .get("id").toString());
        tx.executeWithoutResult(s -> service.confirmReceipt(rid));
        String txId = jdbc.queryForObject("SELECT id::text FROM inventory_transactions", String.class);
        assertThrows(Exception.class, () -> jdbc.update("UPDATE inventory_transactions SET quantity_delta = 99 WHERE id = ?::uuid", txId));
        tx.executeWithoutResult(s -> service.reverse(txId));
        assertEquals(0, balance(3, 1));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM inventory_transactions", Integer.class));
        // Idempotent reversal
        tx.executeWithoutResult(s -> service.reverse(txId));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM inventory_transactions", Integer.class));
    }

    @Test
    void concurrentSalesDeductionsNeverOversellOrDoubleDeduct() throws Exception {
        String rid = tx.execute(s -> service.createReceipt(new InventoryService.ReceiptInput(
                "GR-CONC", 1L, 1L, null, List.of(new InventoryService.LineInput(4L, 5, BigDecimal.ONE)), "idem-conc"))
                .get("id").toString());
        tx.executeWithoutResult(s -> service.confirmReceipt(rid));
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            UUID orderId = UUID.randomUUID();
            String number = "SO-CONC-" + i;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    tx.executeWithoutResult(s -> service.deductForOrder(new InventoryService.DeductionInput(
                            orderId, number, List.of(new InventoryService.DeductionLine(4L, 1L, 2)),
                            "order-confirm:" + orderId)));
                    return true;
                } catch (edu.devops.warehouse.common.ApiErrors.Conflict e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int successes = 0;
        for (Future<Boolean> f : futures) if (f.get(20, TimeUnit.SECONDS)) successes++;
        pool.shutdown();
        assertEquals(2, successes, "Only 2 of 8 deductions of 2 units from 5 should succeed");
        assertEquals(1, balance(4, 1));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM inventory_transactions WHERE type='SALES_DEDUCTION'", Integer.class));
    }

    @Test
    void duplicateOrderDeductionWithSameOrderIdIsIdempotent() {
        String rid = tx.execute(s -> service.createReceipt(new InventoryService.ReceiptInput(
                "GR-DED", 1L, 1L, null, List.of(new InventoryService.LineInput(5L, 3, BigDecimal.ONE)), "idem-ded"))
                .get("id").toString());
        tx.executeWithoutResult(s -> service.confirmReceipt(rid));
        UUID orderId = UUID.randomUUID();
        var input = new InventoryService.DeductionInput(orderId, "SO-DED",
                List.of(new InventoryService.DeductionLine(5L, 1L, 2)), "order-confirm:" + orderId);
        tx.executeWithoutResult(s -> service.deductForOrder(input));
        tx.executeWithoutResult(s -> service.deductForOrder(input));
        assertEquals(1, balance(5, 1));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM sales_deductions WHERE order_id=?::uuid", Integer.class, orderId.toString()));
    }
}
