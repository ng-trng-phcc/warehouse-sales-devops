package edu.devops.warehouse.reportingservice;

import edu.devops.warehouse.common.CorrelationFilter;
import edu.devops.warehouse.common.EventEnvelope;
import edu.devops.warehouse.common.ExternalCalls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
public class ReportingService {
    private static final Logger log = LoggerFactory.getLogger(ReportingService.class);
    private final JdbcTemplate jdbc;
    private final ExternalCalls external;
    private final String inventoryUrl;

    public ReportingService(JdbcTemplate jdbc, ExternalCalls external,
                            @Value("${app.inventory-url:http://inventory-service:8084}") String inventoryUrl) {
        this.jdbc = jdbc;
        this.external = external;
        this.inventoryUrl = inventoryUrl;
    }

    @SuppressWarnings("unchecked")
    @Transactional
    public void onEvent(EventEnvelope event) {
        String id = event.eventId().toString();
        try {
            jdbc.update("INSERT INTO processed_events (event_id, event_type, correlation_id) VALUES (?::uuid, ?, ?)",
                    id, event.eventType(), event.correlationId());
        } catch (DuplicateKeyException dup) {
            log.info("Duplicate event {} ignored (idempotent consumer)", id);
            return;
        }
        Map<String, Object> p = event.payload() instanceof Map ? (Map<String, Object>) event.payload() : Map.of();
        Instant occurred = event.occurredAt() == null ? Instant.now() : Instant.parse(event.occurredAt());
        switch (event.eventType()) {
            case "inventory.received.v1" -> recordMovement(event, "RECEIPT", num(p.get("productId")),
                    num(p.get("locationId")), num(p.get("warehouseId")), num(p.get("supplierId")),
                    null, intNum(p.get("quantity")), occurred);
            case "inventory.issued.v1" -> recordMovement(event, "ISSUE", num(p.get("productId")),
                    num(p.get("locationId")), null, null, null, -intNum(p.get("quantity")), occurred);
            case "inventory.adjusted.v1", "inventory.reversed.v1" -> recordMovement(event,
                    "inventory.reversed.v1".equals(event.eventType()) ? "REVERSAL" : "ADJUSTMENT",
                    num(p.get("productId")), num(p.get("locationId")), null, null, null,
                    intNum(p.get("quantityDelta")), occurred);
            case "inventory.deducted.v1" -> {
                String orderId = str(p.get("orderId"));
                List<Map<String, Object>> lines = (List<Map<String, Object>>) p.getOrDefault("lines", List.of());
                for (Map<String, Object> line : lines) {
                    recordMovement(event, "SALES_DEDUCTION", num(line.get("productId")),
                            num(line.get("locationId")), null, null,
                            orderId == null ? null : UUID.fromString(orderId), -intNum(line.get("quantity")), occurred);
                }
            }
            case "sales.order.confirmed.v1" -> jdbc.update("""
                    INSERT INTO sales_order_summaries
                    (order_id, order_number, total_amount, line_count, confirmed_at, correlation_id)
                    VALUES (?::uuid, ?, ?, ?, ?, ?)
                    """, str(p.get("orderId")), str(p.get("orderNumber")),
                    new BigDecimal(str(p.getOrDefault("totalAmount", "0"))),
                    num(p.getOrDefault("lineCount", 0)), occurred, event.correlationId());
            default -> log.warn("Unknown event type {} (id {})", event.eventType(), id);
        }
        log.info("Processed event {} ({})", id, event.eventType());
    }

    private void recordMovement(EventEnvelope event, String type, Long productId, Long locationId,
                                Long warehouseId, Long supplierId, UUID orderId, int delta, Instant occurred) {
        jdbc.update("""
                INSERT INTO inventory_movements (event_id, occurred_at, movement_type, product_id,
                    location_id, warehouse_id, supplier_id, order_id, quantity_delta, correlation_id)
                VALUES (?::uuid, ?, ?, ?, ?, ?, ?, ?::uuid, ?, ?)
                """, event.eventId().toString(), java.sql.Timestamp.from(occurred), type, productId, locationId, warehouseId,
                supplierId, orderId, delta, event.correlationId());
        String col = switch (type) {
            case "RECEIPT" -> "total_received";
            case "ISSUE" -> "total_issued";
            case "ADJUSTMENT", "REVERSAL" -> "total_adjusted";
            case "SALES_DEDUCTION" -> "total_deducted";
            default -> "net_change";
        };
        String sql = String.format("""
                INSERT INTO stock_summaries (product_id, location_id, %s, net_change)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (product_id, location_id) DO UPDATE SET
                    %s = stock_summaries.%s + EXCLUDED.%s,
                    net_change = stock_summaries.net_change + EXCLUDED.net_change,
                    last_updated = now()
                """, col, col, col, col);
        jdbc.update(sql, productId, locationId, Math.abs(delta), delta);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> reconcile() {
        Map<String, Integer> live = new HashMap<>();
        List<Map<String, Object>> balances = external.get(inventoryUrl + "/api/inventory/balances", List.class);
        for (Map<String, Object> b : balances) {
            live.put(key(num(b.get("product_id")), num(b.get("location_id"))),
                    ((Number) b.get("quantity_on_hand")).intValue());
        }
        Map<String, Integer> reported = new HashMap<>();
        for (Map<String, Object> s : jdbc.queryForList("SELECT * FROM stock_summaries")) {
            reported.put(key(num(s.get("product_id")), num(s.get("location_id"))),
                    ((Number) s.get("net_change")).intValue());
        }
        Set<String> keys = new HashSet<>(live.keySet());
        keys.addAll(reported.keySet());
        List<Map<String, Object>> mismatches = new ArrayList<>();
        for (String k : keys) {
            int l = live.getOrDefault(k, 0);
            int r = reported.getOrDefault(k, 0);
            if (l != r) mismatches.add(Map.of("key", k, "inventoryBalance", l, "reportedNetChange", r));
        }
        return Map.of("consistent", mismatches.isEmpty(), "checkedKeys", keys.size(), "mismatches", mismatches);
    }

    private static String key(Long productId, Long locationId) {
        return productId + ":" + locationId;
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static int intNum(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
