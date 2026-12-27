package edu.devops.warehouse.salesorderservice;

import edu.devops.warehouse.common.OutboxRelay;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class SalesOrderController {
    private final SalesOrderService service;
    private final JdbcTemplate jdbc;
    private final OutboxRelay outbox;

    public SalesOrderController(SalesOrderService service, JdbcTemplate jdbc, OutboxRelay outbox) {
        this.service = service;
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return jdbc.queryForList("SELECT * FROM sales_orders ORDER BY created_at DESC LIMIT 200");
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable String id) { return service.order(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@RequestBody SalesOrderService.OrderInput req) {
        return service.createOrder(req);
    }

    @PostMapping("/{id}/confirm")
    public Map<String, Object> confirm(@PathVariable String id) { return service.confirmOrder(id); }

    @PostMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable String id) { return service.cancelOrder(id); }

    @GetMapping("/reconciliation/pending")
    public List<Map<String, Object>> pending() {
        return jdbc.queryForList("SELECT id, order_number, status, created_at FROM sales_orders WHERE status = 'CONFIRMING'");
    }

    @GetMapping("/outbox/status")
    public Map<String, Object> outboxStatus() { return outbox.status(); }
}
