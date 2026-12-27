package edu.devops.warehouse.reportingservice;

import edu.devops.warehouse.common.CommonMessagingConfig;
import edu.devops.warehouse.common.EventEnvelope;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/reports")
public class ReportingController {
    private final ReportingService service;
    private final JdbcTemplate jdbc;
    private final RestClient rabbitMgmt;
    private final String dlqName;
    private final String mgmtUrl;
    private static final Logger log = LoggerFactory.getLogger(ReportingController.class);

    public ReportingController(ReportingService service, JdbcTemplate jdbc,
                               @Value("${app.rabbitmq-management-url:http://rabbitmq:15672}") String mgmtUrl,
                               @Value("${spring.rabbitmq.username:guest}") String user,
                               @Value("${spring.rabbitmq.password:guest}") String pass) {
        this.service = service;
        this.jdbc = jdbc;
        this.mgmtUrl = mgmtUrl;
        this.dlqName = CommonMessagingConfig.REPORTING_DLQ;
        this.rabbitMgmt = RestClient.builder().baseUrl(mgmtUrl)
                .defaultHeaders(h -> h.setBasicAuth(user, pass)).build();
    }

    @RabbitListener(queues = CommonMessagingConfig.REPORTING_QUEUE)
    public void consume(EventEnvelope event) {
        service.onEvent(event);
    }

    @GetMapping("/movements")
    public List<Map<String, Object>> movements() {
        return jdbc.queryForList("SELECT * FROM inventory_movements ORDER BY occurred_at DESC LIMIT 300");
    }

    @GetMapping("/summary")
    public List<Map<String, Object>> summary() {
        return jdbc.queryForList("SELECT * FROM stock_summaries ORDER BY location_id, product_id");
    }

    @GetMapping("/sales")
    public List<Map<String, Object>> sales() {
        return jdbc.queryForList("SELECT * FROM sales_order_summaries ORDER BY confirmed_at DESC LIMIT 200");
    }

    @GetMapping("/consumer/status")
    public Map<String, Object> consumerStatus() {
        Long processed = jdbc.queryForObject("SELECT count(*) FROM processed_events", Long.class);
        int dlq = -1;
        try {
            Map<?, ?> q = rabbitMgmt.get().uri(java.net.URI.create(mgmtUrl + "/api/queues/%2F/" + dlqName))
                    .retrieve().body(Map.class);
            if (q != null && q.get("messages") instanceof Number n) dlq = n.intValue();
        } catch (Exception ignored) { /* management plugin unavailable */ }
        return Map.of("processedEvents", processed == null ? 0 : processed, "dlqPending", dlq);
    }

    @GetMapping("/reconciliation")
    public Map<String, Object> reconciliation() {
        return service.reconcile();
    }

    @PostMapping("/alerts")
    public Map<String, Object> alertSink(@RequestBody(required = false) Map<String, Object> alert) {
        log.warn("Received alert notification: {}", alert);
        return Map.of("received", true);
    }
}
