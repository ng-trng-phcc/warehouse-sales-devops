package edu.devops.warehouse.salesorderservice;

import edu.devops.warehouse.common.ApiErrors;
import edu.devops.warehouse.common.CorrelationFilter;
import edu.devops.warehouse.common.ExternalCalls;
import edu.devops.warehouse.common.OutboxRelay;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;

import java.math.BigDecimal;
import java.util.*;

@Service
public class SalesOrderService {
    private static final Logger log = LoggerFactory.getLogger(SalesOrderService.class);
    private final JdbcTemplate jdbc;
    private final ExternalCalls external;
    private final OutboxRelay outbox;
    private final String productUrl;
    private final String warehouseUrl;
    private final String inventoryUrl;

    public SalesOrderService(JdbcTemplate jdbc, ExternalCalls external, OutboxRelay outbox,
                             @Value("${app.product-url:http://product-service:8081}") String productUrl,
                             @Value("${app.warehouse-url:http://warehouse-service:8083}") String warehouseUrl,
                             @Value("${app.inventory-url:http://inventory-service:8084}") String inventoryUrl) {
        this.jdbc = jdbc;
        this.external = external;
        this.outbox = outbox;
        this.productUrl = productUrl;
        this.warehouseUrl = warehouseUrl;
        this.inventoryUrl = inventoryUrl;
    }

    public record LineInput(Long productId, Long locationId, Integer quantity, BigDecimal unitPrice) {}
    public record OrderInput(String orderNumber, String customerReference, List<LineInput> lines,
                             String idempotencyKey) {}

    private static String correlation() {
        String id = MDC.get(CorrelationFilter.MDC_KEY);
        return id != null ? id : UUID.randomUUID().toString();
    }

    private static UUID parseUuid(String s) {
        try { return UUID.fromString(s); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Invalid order id: " + s); }
    }

    @Transactional
    public Map<String, Object> createOrder(OrderInput req) {
        if (req.lines() == null || req.lines().isEmpty()) {
            throw new IllegalArgumentException("lines must not be empty");
        }
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT id FROM sales_orders WHERE idempotency_key = ?", req.idempotencyKey());
            if (!existing.isEmpty()) return order(existing.get(0).get("id").toString());
        }
        for (LineInput l : req.lines()) {
            if (l.productId() == null || l.locationId() == null || l.quantity() == null || l.quantity() <= 0) {
                throw new IllegalArgumentException("Each line needs productId, locationId and positive quantity");
            }
            external.get(productUrl + "/api/products/" + l.productId(), Map.class);
            external.get(warehouseUrl + "/api/warehouses/locations/" + l.locationId(), Map.class);
            Map<String, Object> avail = external.get(inventoryUrl + "/api/inventory/availability?productId="
                    + l.productId() + "&locationId=" + l.locationId(), Map.class);
            int available = ((Number) avail.get("availableUnits")).intValue();
            if (available < l.quantity()) {
                throw new ApiErrors.Conflict("Insufficient available stock for product " + l.productId()
                        + " at location " + l.locationId() + " (available " + available + ", requested " + l.quantity() + ")");
            }
        }
        String number = req.orderNumber() != null && !req.orderNumber().isBlank()
                ? req.orderNumber() : "SO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID id = UUID.randomUUID();
        BigDecimal total = BigDecimal.ZERO;
        for (LineInput l : req.lines()) {
            Map<String, Object> product = external.get(productUrl + "/api/products/" + l.productId(), Map.class);
            BigDecimal price = l.unitPrice() != null ? l.unitPrice()
                    : new BigDecimal(product.get("unit_price").toString());
            total = total.add(price.multiply(BigDecimal.valueOf(l.quantity())));
        }
        jdbc.update("""
                INSERT INTO sales_orders (id, order_number, customer_reference, status, total_amount,
                    idempotency_key, correlation_id)
                VALUES (?::uuid, ?, ?, 'DRAFT', ?, ?, ?)
                """, id.toString(), number, req.customerReference(), total, req.idempotencyKey(), correlation());
        for (LineInput l : req.lines()) {
            Map<String, Object> product = external.get(productUrl + "/api/products/" + l.productId(), Map.class);
            BigDecimal price = l.unitPrice() != null ? l.unitPrice()
                    : new BigDecimal(product.get("unit_price").toString());
            jdbc.update("""
                    INSERT INTO sales_order_lines (id, order_id, product_id, location_id, quantity, unit_price)
                    VALUES (?::uuid, ?::uuid, ?, ?, ?, ?)
                    """, UUID.randomUUID().toString(), id.toString(), l.productId(), l.locationId(),
                    l.quantity(), price);
        }
        log.info("Created sales order {} ({} lines, total {})", number, req.lines().size(), total);
        return order(id.toString());
    }

    public Map<String, Object> order(String id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM sales_orders WHERE id = ?::uuid", id);
        if (rows.isEmpty()) throw new NoSuchElementException("Sales order not found: " + id);
        Map<String, Object> result = new LinkedHashMap<>(rows.get(0));
        result.put("lines", jdbc.queryForList(
                "SELECT * FROM sales_order_lines WHERE order_id = ?::uuid ORDER BY product_id", id));
        return result;
    }

    @Transactional
    public Map<String, Object> markConfirming(String id) {
        UUID uuid = parseUuid(id);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT status FROM sales_orders WHERE id = ?::uuid FOR UPDATE", uuid.toString());
        if (rows.isEmpty()) throw new NoSuchElementException("Sales order not found: " + id);
        String status = rows.get(0).get("status").toString();
        if ("CONFIRMED".equals(status)) return order(id);
        if ("CANCELLED".equals(status)) throw new ApiErrors.Conflict("Cancelled order cannot be confirmed");
        jdbc.update("UPDATE sales_orders SET status = 'CONFIRMING' WHERE id = ?::uuid", uuid.toString());
        return order(id);
    }

    public Map<String, Object> confirmOrder(String id) {
        UUID uuid = parseUuid(id);
        Map<String, Object> current = markConfirming(id);
        if ("CONFIRMED".equals(current.get("status"))) return current;
        Map<String, Object> order = order(id);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) order.get("lines");
        List<Map<String, Object>> deductionLines = lines.stream()
                .map(l -> Map.<String, Object>of("productId", l.get("product_id"),
                        "locationId", l.get("location_id"), "quantity", l.get("quantity")))
                .toList();
        Map<String, Object> deductionRequest = Map.of(
                "orderId", uuid.toString(),
                "orderNumber", order.get("order_number"),
                "lines", deductionLines,
                "idempotencyKey", "order-confirm:" + uuid);
        try {
            external.post(inventoryUrl + "/api/inventory/sales-deductions", deductionRequest, Map.class);
        } catch (HttpClientErrorException.Conflict ex) {
            markFailed(id);
            throw new ApiErrors.Conflict(ex.getResponseBodyAsString());
        } catch (Exception ex) {
            // Uncertain outcome: leave CONFIRMING for reconciliation, never double-deduct.
            log.warn("Uncertain deduction outcome for order {}; awaiting reconciliation: {}", id, ex.getMessage());
            return order(id);
        }
        return finalizeConfirmed(id);
    }

    @Transactional
    public Map<String, Object> finalizeConfirmed(String id) {
        UUID uuid = parseUuid(id);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM sales_orders WHERE id = ?::uuid FOR UPDATE", uuid.toString());
        if (rows.isEmpty()) throw new NoSuchElementException("Sales order not found: " + id);
        if (!"CONFIRMED".equals(rows.get(0).get("status"))) {
            jdbc.update("UPDATE sales_orders SET status = 'CONFIRMED', confirmed_at = now() WHERE id = ?::uuid", uuid.toString());
            outbox.publish(jdbc, "SALES_ORDER", uuid.toString(), "sales.order.confirmed.v1",
                    "sales.order.confirmed.v1", Map.of(
                            "orderId", uuid.toString(), "orderNumber", rows.get(0).get("order_number"),
                            "totalAmount", rows.get(0).get("total_amount"), "lineCount",
                            jdbc.queryForObject("SELECT count(*) FROM sales_order_lines WHERE order_id = ?::uuid",
                                    Integer.class, uuid.toString()),
                            "confirmedAt", java.time.Instant.now().toString()), correlation());
            log.info("Confirmed sales order {}", rows.get(0).get("order_number"));
        }
        return order(id);
    }

    @Transactional
    public void markFailed(String id) {
        jdbc.update("UPDATE sales_orders SET status = 'FAILED' WHERE id = ?::uuid AND status <> 'CONFIRMED'", id);
        log.warn("Sales order {} marked FAILED (stock not deducted)", id);
    }

    @Transactional
    public Map<String, Object> cancelOrder(String id) {
        UUID uuid = parseUuid(id);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT status FROM sales_orders WHERE id = ?::uuid FOR UPDATE", id);
        if (rows.isEmpty()) throw new NoSuchElementException("Sales order not found: " + id);
        String status = rows.get(0).get("status").toString();
        if ("CONFIRMED".equals(status)) throw new ApiErrors.Conflict("Confirmed order cannot be cancelled; use stock adjustment/reversal");
        jdbc.update("UPDATE sales_orders SET status = 'CANCELLED' WHERE id = ?::uuid", id);
        return order(uuid.toString());
    }

    @Scheduled(fixedDelayString = "${app.reconciliation.poll-ms:30000}")
    public void reconcilePending() {
        List<Map<String, Object>> pending = jdbc.queryForList("""
                SELECT id FROM sales_orders WHERE status = 'CONFIRMING' AND created_at < now() - interval '5 seconds'
                """);
        for (Map<String, Object> row : pending) {
            String id = row.get("id").toString();
            try {
                Map<String, Object> status = external.get(
                        inventoryUrl + "/api/inventory/sales-deductions/" + id, Map.class);
                if (Boolean.TRUE.equals(status.get("deducted"))) {
                    finalizeConfirmed(id);
                } else {
                    markFailed(id);
                }
            } catch (Exception ex) {
                log.warn("Reconciliation still pending for order {}: {}", id, ex.getMessage());
            }
        }
    }
}
