package edu.devops.warehouse.inventoryservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.devops.warehouse.common.ApiErrors;
import edu.devops.warehouse.common.CorrelationFilter;
import edu.devops.warehouse.common.ExternalCalls;
import edu.devops.warehouse.common.OutboxRelay;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
public class InventoryService {
    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);
    private final JdbcTemplate jdbc;
    private final ExternalCalls external;
    private final OutboxRelay outbox;
    private final ObjectMapper mapper;
    private final String warehouseUrl;

    public InventoryService(JdbcTemplate jdbc, ExternalCalls external, OutboxRelay outbox,
                            ObjectMapper mapper, @Value("${app.warehouse-url:http://warehouse-service:8083}") String warehouseUrl) {
        this.jdbc = jdbc;
        this.external = external;
        this.outbox = outbox;
        this.mapper = mapper;
        this.warehouseUrl = warehouseUrl;
    }

    public record LineInput(Long productId, Integer quantity, BigDecimal unitCost) {}

    public record ReceiptInput(String receiptNumber, Long supplierId, Long locationId, String expectedAt,
                               List<LineInput> lines, String idempotencyKey) {}
    public record IssueInput(String issueNumber, Long locationId, List<LineInput> lines,
                             String idempotencyKey, String note) {}
    public record AdjustmentInput(Long productId, Long locationId, Integer quantityDelta,
                                  String reason, String idempotencyKey) {}
    public record DeductionLine(Long productId, Long locationId, Integer quantity) {}
    public record DeductionInput(UUID orderId, String orderNumber, List<DeductionLine> lines, String idempotencyKey) {}

    private static String correlation() {
        String id = MDC.get(CorrelationFilter.MDC_KEY);
        return id != null ? id : UUID.randomUUID().toString();
    }

    private Map<String, Object> capacity(long locationId) {
        return external.get(warehouseUrl + "/api/warehouses/locations/" + locationId + "/capacity", Map.class);
    }

    private void lockLocation(long locationId) {
        jdbc.execute("SELECT pg_advisory_xact_lock(" + locationId + ")");
    }

    private int lockBalance(long productId, long locationId) {
        jdbc.update("""
                INSERT INTO stock_balances (product_id, location_id, quantity_on_hand)
                VALUES (?, ?, 0) ON CONFLICT DO NOTHING
                """, productId, locationId);
        return jdbc.queryForObject("""
                SELECT quantity_on_hand FROM stock_balances WHERE product_id = ? AND location_id = ? FOR UPDATE
                """, Integer.class, productId, locationId);
    }

    private int usedUnits(long locationId) {
        Integer used = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity_on_hand), 0) FROM stock_balances WHERE location_id = ?",
                Integer.class, locationId);
        return used == null ? 0 : used;
    }

    private Map<String, Object> recordTransaction(String type, String refType, String refId,
                                                  long productId, long locationId, int delta,
                                                  int before, String idempotencyKey, String note) {
        UUID id = UUID.randomUUID();
        int after = before + delta;
        jdbc.update("""
                INSERT INTO inventory_transactions
                (id, type, reference_type, reference_id, product_id, location_id, quantity_delta,
                 quantity_before, quantity_after, idempotency_key, correlation_id, note)
                VALUES (?::uuid, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id.toString(), type, refType, refId, productId, locationId, delta, before, after,
                idempotencyKey, correlation(), note);
        return Map.of("id", id, "type", type, "productId", productId, "locationId", locationId,
                "quantityDelta", delta, "quantityBefore", before, "quantityAfter", after);
    }

    private int applyDelta(long productId, long locationId, int delta, String type,
                           String refType, String refId, String idemKey, String note,
                           Integer capacityUnits) {
        if (capacityUnits != null) lockLocation(locationId);
        int before = lockBalance(productId, locationId);
        if (delta < 0 && before + delta < 0) {
            throw new ApiErrors.Conflict("Insufficient stock for product " + productId
                    + " at location " + locationId + " (available " + before + ", requested " + (-delta) + ")");
        }
        if (capacityUnits != null && delta > 0 && usedUnits(locationId) + delta > capacityUnits) {
            throw new ApiErrors.Conflict("Storage capacity exceeded at location " + locationId
                    + " (capacity " + capacityUnits + ", used " + usedUnits(locationId) + ", incoming " + delta + ")");
        }
        jdbc.update("""
                UPDATE stock_balances SET quantity_on_hand = quantity_on_hand + ?,
                       version = version + 1, updated_at = now()
                WHERE product_id = ? AND location_id = ?
                """, delta, productId, locationId);
        recordTransaction(type, refType, refId, productId, locationId, delta, before, idemKey, note);
        return before + delta;
    }

    private void validateLines(List<LineInput> lines) {
        if (lines == null || lines.isEmpty()) throw new IllegalArgumentException("lines must not be empty");
        for (LineInput l : lines) {
            if (l.productId() == null || l.quantity() == null || l.quantity() <= 0) {
                throw new IllegalArgumentException("Each line requires productId and positive quantity");
            }
        }
    }

    @Transactional
    public Map<String, Object> createReceipt(ReceiptInput req) {
        if (req.supplierId() == null || req.locationId() == null) {
            throw new IllegalArgumentException("supplierId and locationId are required");
        }
        validateLines(req.lines());
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT * FROM goods_receipts WHERE idempotency_key = ?", req.idempotencyKey());
            if (!existing.isEmpty()) return receipt(existing.get(0).get("id").toString());
        }
        String number = req.receiptNumber() != null && !req.receiptNumber().isBlank()
                ? req.receiptNumber() : "GR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO goods_receipts (id, receipt_number, supplier_id, location_id, status,
                    expected_at, idempotency_key, correlation_id)
                VALUES (?::uuid, ?, ?, ?, 'DRAFT', ?, ?, ?)
                """, id.toString(), number, req.supplierId(), req.locationId(),
                req.expectedAt() == null ? null : java.sql.Timestamp.from(Instant.parse(req.expectedAt())),
                req.idempotencyKey(), correlation());
        for (LineInput l : req.lines()) {
            jdbc.update("""
                    INSERT INTO goods_receipt_lines (id, receipt_id, product_id, quantity, unit_cost)
                    VALUES (?::uuid, ?::uuid, ?, ?, ?)
                    """, UUID.randomUUID().toString(), id.toString(), l.productId(), l.quantity(),
                    l.unitCost() == null ? BigDecimal.ZERO : l.unitCost());
        }
        log.info("Created goods receipt {} (supplier {}, lines {})", number, req.supplierId(), req.lines().size());
        return receipt(id.toString());
    }

    public Map<String, Object> receipt(String id) {
        List<Map<String, Object>> rs = jdbc.queryForList("SELECT * FROM goods_receipts WHERE id = ?::uuid", id);
        if (rs.isEmpty()) throw new NoSuchElementException("Receipt not found: " + id);
        Map<String, Object> result = new LinkedHashMap<>(rs.get(0));
        result.put("lines", jdbc.queryForList("SELECT * FROM goods_receipt_lines WHERE receipt_id = ?::uuid ORDER BY product_id", id));
        return result;
    }

    @Transactional
    public Map<String, Object> confirmReceipt(String id) {
        UUID uuid = parseUuid(id);
        List<Map<String, Object>> rs = jdbc.queryForList(
                "SELECT * FROM goods_receipts WHERE id = ?::uuid FOR UPDATE", uuid.toString());
        if (rs.isEmpty()) throw new NoSuchElementException("Receipt not found: " + id);
        Map<String, Object> receipt = rs.get(0);
        if ("CONFIRMED".equals(receipt.get("status"))) {
            log.info("Receipt {} already confirmed (idempotent)", receipt.get("receipt_number"));
            return receipt(id);
        }
        long locationId = ((Number) receipt.get("location_id")).longValue();
        lockLocation(locationId);
        Map<String, Object> cap = capacity(locationId);
        int capacityUnits = ((Number) cap.get("capacityUnits")).intValue();
        Long warehouseId = cap.get("warehouseId") instanceof Number n ? n.longValue() : null;
        List<Map<String, Object>> lines = jdbc.queryForList(
                "SELECT * FROM goods_receipt_lines WHERE receipt_id = ?::uuid ORDER BY product_id", uuid.toString());
        for (Map<String, Object> line : lines) {
            long productId = ((Number) line.get("product_id")).longValue();
            int qty = ((Number) line.get("quantity")).intValue();
            int after = applyDelta(productId, locationId, qty, "RECEIPT", "GOODS_RECEIPT", uuid.toString(),
                    "receipt-confirm:" + uuid + ":" + productId, "Goods receipt " + receipt.get("receipt_number"),
                    capacityUnits);
            outbox.publish(jdbc, "GOODS_RECEIPT", uuid.toString(), "inventory.received.v1",
                    "inventory.received.v1", Map.of(
                            "receiptId", uuid.toString(), "receiptNumber", receipt.get("receipt_number"),
                            "supplierId", receipt.get("supplier_id"), "warehouseId", warehouseId == null ? 0 : warehouseId,
                            "locationId", locationId, "productId", productId, "quantity", qty,
                            "unitCost", line.get("unit_cost"), "quantityAfter", after), correlation());
        }
        jdbc.update("UPDATE goods_receipts SET status = 'CONFIRMED', warehouse_id = ?, confirmed_at = now() WHERE id = ?::uuid",
                warehouseId, uuid.toString());
        log.info("Confirmed goods receipt {} -> stock increased", receipt.get("receipt_number"));
        return receipt(id);
    }

    @Transactional
    public Map<String, Object> createIssue(IssueInput req) {
        validateLines(req.lines());
        if (req.locationId() == null) throw new IllegalArgumentException("locationId is required");
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT * FROM stock_issues WHERE idempotency_key = ?", req.idempotencyKey());
            if (!existing.isEmpty()) return issue(existing.get(0).get("id").toString());
        }
        long locationId = req.locationId();
        lockLocation(locationId);
        String number = req.issueNumber() != null && !req.issueNumber().isBlank()
                ? req.issueNumber() : "ISS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID id = UUID.randomUUID();
        Map<String, Object> cap = capacity(locationId);
        int capacityUnits = ((Number) cap.get("capacityUnits")).intValue();
        jdbc.update("""
                INSERT INTO stock_issues (id, issue_number, location_id, status, idempotency_key, correlation_id, note)
                VALUES (?::uuid, ?, ?, 'CONFIRMED', ?, ?, ?)
                """, id.toString(), number, locationId, req.idempotencyKey(), correlation(), req.note());
        for (LineInput l : req.lines()) {
            jdbc.update("INSERT INTO stock_issue_lines (id, issue_id, product_id, quantity) VALUES (?::uuid, ?::uuid, ?, ?)",
                    UUID.randomUUID().toString(), id.toString(), l.productId(), l.quantity());
            applyDelta(l.productId(), locationId, -l.quantity(), "ISSUE", "STOCK_ISSUE", id.toString(),
                    "issue:" + id + ":" + l.productId(), "Stock issue " + number, capacityUnits);
            outbox.publish(jdbc, "STOCK_ISSUE", id.toString(), "inventory.issued.v1", "inventory.issued.v1",
                    Map.of("issueId", id.toString(), "issueNumber", number, "locationId", locationId,
                            "productId", l.productId(), "quantity", l.quantity()), correlation());
        }
        log.info("Created and confirmed stock issue {}", number);
        return issue(id.toString());
    }

    public Map<String, Object> issue(String id) {
        List<Map<String, Object>> rs = jdbc.queryForList("SELECT * FROM stock_issues WHERE id = ?::uuid", id);
        if (rs.isEmpty()) throw new NoSuchElementException("Issue not found: " + id);
        Map<String, Object> result = new LinkedHashMap<>(rs.get(0));
        result.put("lines", jdbc.queryForList("SELECT * FROM stock_issue_lines WHERE issue_id = ?::uuid ORDER BY product_id", id));
        return result;
    }

    @Transactional
    public Map<String, Object> adjust(AdjustmentInput req) {
        if (req.productId() == null || req.locationId() == null || req.quantityDelta() == null
                || req.quantityDelta() == 0) {
            throw new IllegalArgumentException("productId, locationId and non-zero quantityDelta are required");
        }
        if (req.reason() == null || req.reason().isBlank()) {
            throw new IllegalArgumentException("reason is required");
        }
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT * FROM adjustments WHERE idempotency_key = ?", req.idempotencyKey());
            if (!existing.isEmpty()) return existing.get(0);
        }
        UUID id = UUID.randomUUID();
        Integer capacityUnits = req.quantityDelta() > 0
                ? ((Number) capacity(req.locationId()).get("capacityUnits")).intValue() : null;
        int after = applyDelta(req.productId(), req.locationId(), req.quantityDelta(), "ADJUSTMENT",
                "ADJUSTMENT", id.toString(), "adjustment:" + id, req.reason(), capacityUnits);
        jdbc.update("""
                INSERT INTO adjustments (id, product_id, location_id, quantity_delta, reason,
                    idempotency_key, correlation_id)
                VALUES (?::uuid, ?, ?, ?, ?, ?, ?)
                """, id.toString(), req.productId(), req.locationId(), req.quantityDelta(), req.reason(),
                req.idempotencyKey(), correlation());
        outbox.publish(jdbc, "ADJUSTMENT", id.toString(), "inventory.adjusted.v1", "inventory.adjusted.v1",
                Map.of("adjustmentId", id.toString(), "locationId", req.locationId(), "productId", req.productId(),
                        "quantityDelta", req.quantityDelta(), "reason", req.reason(), "quantityAfter", after),
                correlation());
        log.info("Applied adjustment {} ({}) on product {} at location {}", id, req.quantityDelta(),
                req.productId(), req.locationId());
        return jdbc.queryForMap("SELECT * FROM adjustments WHERE id = ?::uuid", id.toString());
    }

    @Transactional
    public Map<String, Object> reverse(String transactionId) {
        UUID txId = parseUuid(transactionId);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM inventory_transactions WHERE id = ?::uuid FOR UPDATE", txId.toString());
        if (rows.isEmpty()) throw new NoSuchElementException("Transaction not found: " + transactionId);
        Map<String, Object> tx = rows.get(0);
        if ("REVERSAL".equals(tx.get("type"))) {
            throw new ApiErrors.Conflict("Reversal transactions cannot be reversed");
        }
        String idemKey = "reversal:" + txId;
        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT * FROM inventory_transactions WHERE idempotency_key = ?", idemKey);
        if (!existing.isEmpty()) return existing.get(0);
        int delta = -((Number) tx.get("quantity_delta")).intValue();
        long productId = ((Number) tx.get("product_id")).longValue();
        long locationId = ((Number) tx.get("location_id")).longValue();
        Integer capacityUnits = delta > 0
                ? ((Number) capacity(locationId).get("capacityUnits")).intValue() : null;
        applyDelta(productId, locationId, delta, "REVERSAL", "TRANSACTION", txId.toString(), idemKey,
                "Reversal of " + txId, capacityUnits);
        String reversalId = jdbc.queryForObject(
                "SELECT id::text FROM inventory_transactions WHERE idempotency_key = ?", String.class, idemKey);
        outbox.publish(jdbc, "TRANSACTION", txId.toString(), "inventory.adjusted.v1", "inventory.adjusted.v1",
                Map.of("adjustmentId", reversalId, "reversalOf", txId.toString(), "locationId", locationId,
                        "productId", productId, "quantityDelta", delta, "reason", "REVERSAL"), correlation());
        log.info("Reversed transaction {} with new transaction {}", txId, reversalId);
        return jdbc.queryForMap("SELECT * FROM inventory_transactions WHERE id = ?::uuid", reversalId);
    }

    @Transactional
    public Map<String, Object> deductForOrder(DeductionInput req) {
        if (req.orderId() == null || req.lines() == null || req.lines().isEmpty()) {
            throw new IllegalArgumentException("orderId and lines are required");
        }
        String orderId = req.orderId().toString();
        // PK on order_id serializes concurrent duplicate deduction calls; retries see the committed result.
        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT result::text AS result FROM sales_deductions WHERE order_id = ?::uuid", orderId);
        if (!existing.isEmpty()) {
            log.info("Duplicate sales deduction for order {} ignored (idempotent)", orderId);
            return parseResult(existing.get(0).get("result").toString());
        }
        jdbc.update("""
                INSERT INTO sales_deductions (order_id, order_number, idempotency_key, status, correlation_id)
                VALUES (?::uuid, ?, ?, 'PROCESSING', ?)
                """, orderId, req.orderNumber(), req.idempotencyKey(), correlation());
        for (DeductionLine l : req.lines()) {
            if (l.quantity() == null || l.quantity() <= 0) {
                throw new IllegalArgumentException("Deduction quantity must be positive");
            }
            lockLocation(l.locationId());
            applyDelta(l.productId(), l.locationId(), -l.quantity(), "SALES_DEDUCTION", "SALES_ORDER", orderId,
                    "order-deduct:" + orderId + ":" + l.productId + ":" + l.locationId,
                    "Sales order " + req.orderNumber(), null);
        }
        Map<String, Object> result = Map.of("orderId", orderId, "status", "DEDUCTED", "deducted", true);
        String json = toJson(result);
        jdbc.update("UPDATE sales_deductions SET status = 'DEDUCTED', result = ?::jsonb WHERE order_id = ?::uuid", json, orderId);
        outbox.publish(jdbc, "SALES_ORDER", orderId, "inventory.deducted.v1", "inventory.deducted.v1",
                Map.of("orderId", orderId, "orderNumber", req.orderNumber() == null ? "" : req.orderNumber(),
                        "lines", req.lines().stream().map(l -> Map.of("productId", l.productId(),
                                "locationId", l.locationId(), "quantity", l.quantity())).toList()),
                correlation());
        log.info("Deducted stock for sales order {}", req.orderNumber());
        return result;
    }

    private String toJson(Object obj) {
        try { return mapper.writeValueAsString(obj); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseResult(String json) {
        try { return mapper.readValue(json, Map.class); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static UUID parseUuid(String id) {
        try { return UUID.fromString(id); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Invalid UUID: " + id); }
    }
}
