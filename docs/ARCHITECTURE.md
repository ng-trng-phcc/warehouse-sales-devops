# Architecture

```
Browser ──► Nginx Gateway (127.0.0.1:18080)
              ├── /            → React+Vite static UI
              ├── /api/products/*    → product-service (product_db)
              ├── /api/suppliers/*   → supplier-service (supplier_db)
              ├── /api/warehouses/*  → warehouse-service (warehouse_db)
              ├── /api/inventory/*   → inventory-service (inventory_db)
              ├── /api/orders/*      → sales-order-service (sales_db)
              └── /api/reports/*     → reporting-service (reporting_db)
                                             ▲
Sync REST: sales-order → product, warehouse, inventory; inventory → warehouse
Async: services --outbox relay--> RabbitMQ (topic exchange warehouse.sales.events)
                                   --> reporting.events queue (DLQ on failure)
                                   --> reporting-service (idempotent consumer)

Observability: Actuator/Prometheus → Prometheus → Grafana (+ Alertmanager)
               JSON stdout → Fluent Bit → Elasticsearch → Kibana
```

Each service owns exactly one PostgreSQL database and one service-specific role; no cross-DB access.
Correlation ID (`X-Correlation-Id`) is propagated through HTTP headers and RabbitMQ message headers into MDC and JSON logs.

## Consistency model
- Inventory is the source of truth for stock. All mutations are local ACID transactions with row-level locks (`SELECT ... FOR UPDATE`) on `stock_balances`, DB `CHECK (quantity_on_hand >= 0)`, and unique idempotency keys.
- Order confirmation: sales-order sets `CONFIRMING` → calls inventory deduction with `idempotencyKey = order-confirm:{orderId}` (bounded timeout/retry). Inventory validates stock + capacity and deducts atomically. Sales-order then sets `CONFIRMED` and writes an outbox event in one local transaction. Any uncertain outcome is resolved by a reconciliation job that reads the deduction status from inventory.
- Event publication: transactional outbox per publisher + scheduled relay with bounded retries (`max_attempts=5`, exponential backoff). Reporting consumers deduplicate on `event_id` and use bounded RabbitMQ retry + DLQ.
- Confirmed inventory transactions are immutable at the DB level (trigger). Corrections are new `ADJUSTMENT` or `REVERSAL` transactions.
- Capacity: warehouse-service owns `capacity_units` per location; inventory-service owns balances and checks `SUM(quantity_on_hand) + incoming <= capacity_units` during receipt/adjustment confirmation while holding locks.

## Diagrams
- Architecture: `docs/diagrams/architecture.mmd` (also rendered in `docs/architecture.html`)
- Business flow: `docs/diagrams/business-flow.mmd`
