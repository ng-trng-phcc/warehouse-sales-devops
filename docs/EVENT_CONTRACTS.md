# Event contracts

Exchange: `warehouse.sales.events` (topic, durable). Queue: `reporting.events` with `x-dead-letter-exchange=warehouse.sales.dlx`, `x-dead-letter-routing-key=reporting.events.dlq`; queue `reporting.events.dlq` bound to DLX.
Every event envelope: `{"eventId": "<UUID>", "eventType": "...", "occurredAt": "ISO-8601", "correlationId": "...", "payload": {...}}`.
`eventId` is unique and used by reporting for idempotent consumption.

| Routing key | Payload fields | Publisher |
|---|---|---|
| `inventory.received.v1` | `receiptId, receiptNumber, supplierId, warehouseId, locationId, productId, quantity, unitCost` | inventory-service |
| `inventory.issued.v1` | `issueId, issueNumber, locationId, productId, quantity` | inventory-service |
| `inventory.adjusted.v1` | `adjustmentId, locationId, productId, quantityDelta, reason` | inventory-service |
| `inventory.deducted.v1` | `orderId, orderNumber, lines:[{productId,locationId,quantity}]` | inventory-service |
| `sales.order.confirmed.v1` | `orderId, orderNumber, totalAmount, lineCount, confirmedAt` | sales-order-service |

Outbox: each publisher writes the event and payload in the same local DB transaction into `outbox_events`; a scheduled relay publishes with bounded attempts (`max_attempts=5`, exponential backoff) and marks `published_at`.
Consumers: reporting-service wraps `processed_events(event_id)` insertion + projection update in one transaction; duplicate event IDs are skipped. Spring AMQP retry maxAttempts=3 then routes to DLQ.
