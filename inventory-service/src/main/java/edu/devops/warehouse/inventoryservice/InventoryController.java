package edu.devops.warehouse.inventoryservice;

import edu.devops.warehouse.common.OutboxRelay;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {
    private final InventoryService service;
    private final JdbcTemplate jdbc;
    private final OutboxRelay outbox;

    public InventoryController(InventoryService service, JdbcTemplate jdbc, OutboxRelay outbox) {
        this.service = service;
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    @GetMapping("/balances")
    public List<Map<String, Object>> balances(@RequestParam(required = false) Long productId,
                                              @RequestParam(required = false) Long locationId) {
        String sql = "SELECT * FROM stock_balances WHERE 1=1";
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (productId != null) { sql += " AND product_id = ?"; args.add(productId); }
        if (locationId != null) { sql += " AND location_id = ?"; args.add(locationId); }
        return jdbc.queryForList(sql + " ORDER BY location_id, product_id", args.toArray());
    }

    @GetMapping("/availability")
    public Map<String, Object> availability(@RequestParam long productId, @RequestParam long locationId) {
        Integer qty = jdbc.queryForObject(
                "SELECT quantity_on_hand FROM stock_balances WHERE product_id = ? AND location_id = ?",
                Integer.class, productId, locationId);
        return Map.of("productId", productId, "locationId", locationId, "availableUnits", qty == null ? 0 : qty);
    }

    @GetMapping("/receipts")
    public List<Map<String, Object>> receipts() {
        return jdbc.queryForList("SELECT * FROM goods_receipts ORDER BY created_at DESC LIMIT 200");
    }

    @GetMapping("/receipts/{id}")
    public Map<String, Object> receipt(@PathVariable String id) { return service.receipt(id); }

    @PostMapping("/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createReceipt(@RequestBody InventoryService.ReceiptInput req) {
        return service.createReceipt(req);
    }

    @PostMapping("/receipts/{id}/confirm")
    public Map<String, Object> confirmReceipt(@PathVariable String id) { return service.confirmReceipt(id); }

    @GetMapping("/issues")
    public List<Map<String, Object>> issues() {
        return jdbc.queryForList("SELECT * FROM stock_issues ORDER BY created_at DESC LIMIT 200");
    }

    @PostMapping("/issues")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createIssue(@RequestBody InventoryService.IssueInput req) {
        return service.createIssue(req);
    }

    @GetMapping("/adjustments")
    public List<Map<String, Object>> adjustments() {
        return jdbc.queryForList("SELECT * FROM adjustments ORDER BY created_at DESC LIMIT 200");
    }

    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> adjust(@RequestBody InventoryService.AdjustmentInput req) {
        return service.adjust(req);
    }

    @GetMapping("/transactions")
    public List<Map<String, Object>> transactions(@RequestParam(required = false) Long productId,
                                                  @RequestParam(required = false) Long locationId,
                                                  @RequestParam(required = false) String type) {
        String sql = "SELECT * FROM inventory_transactions WHERE 1=1";
        List<Object> args = new java.util.ArrayList<>();
        if (productId != null) { sql += " AND product_id = ?"; args.add(productId); }
        if (locationId != null) { sql += " AND location_id = ?"; args.add(locationId); }
        if (type != null) { sql += " AND type = ?"; args.add(type); }
        return jdbc.queryForList(sql + " ORDER BY created_at DESC, id DESC LIMIT 300", args.toArray());
    }

    @PostMapping("/reversals/{transactionId}")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> reverse(@PathVariable String transactionId) {
        return service.reverse(transactionId);
    }

    @PostMapping("/sales-deductions")
    public Map<String, Object> deductForOrder(@RequestBody InventoryService.DeductionInput req) {
        return service.deductForOrder(req);
    }

    @GetMapping("/sales-deductions/{orderId}")
    public Map<String, Object> deductionStatus(@PathVariable UUID orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT order_id, status, result::text AS result, created_at FROM sales_deductions WHERE order_id = ?::uuid",
                orderId.toString());
        if (rows.isEmpty()) return Map.of("orderId", orderId, "status", "NOT_FOUND", "deducted", false);
        Map<String, Object> row = rows.get(0);
        return Map.of("orderId", orderId, "status", row.get("status"),
                "deducted", "DEDUCTED".equals(row.get("status")));
    }

    @GetMapping("/outbox/status")
    public Map<String, Object> outboxStatus() { return outbox.status(); }
}
