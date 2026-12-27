# API contracts (v1, JSON)

Gateway prefix `/api`; all services also expose `/actuator/health`, `/actuator/prometheus`, `/actuator/info`.
Every response includes `X-Correlation-Id`; requests may supply it. Errors return `{"timestamp","status","error","message","correlationId"}`.

## Product service (routes below are relative to `/api`)
- `GET /categories`, `POST /categories` `{code,name}` → 201 category
- `GET /products`, `GET /products/{id}`, `POST /products` `{sku,name,categoryId,unit,unitPrice,active}` → 201 product
- `GET /health/ping`

## Supplier service (routes below are relative to `/api`)
- `GET /suppliers`, `GET /suppliers/{id}`, `POST /suppliers` `{code,name,contactName,email,phone,active}` → 201

## Warehouse service (routes below are relative to `/api`)
- `GET /warehouses`, `POST /warehouses` `{code,name,address}` → 201
- `GET /locations`, `GET /locations/{id}`, `POST /locations` `{warehouseId,code,name,capacityUnits}` → 201
- `GET /locations/{id}/capacity` → `{id,code,capacityUnits}` (internal REST for inventory capacity check)

## Inventory service (`/api/inventory`)
- `GET /balances` (optional `productId`, `locationId`) → `[{productId,locationId,quantityOnHand,version}]`
- `GET /availability?productId=&locationId=` → `{productId,locationId,availableUnits}`
- `GET /receipts`, `GET /receipts/{id}`
- `POST /receipts` `{receiptNumber,supplierId,locationId,expectedAt,lines:[{productId,quantity,unitCost}],idempotencyKey}` → 201 DRAFT
- `POST /receipts/{id}/confirm` → confirmed receipt (idempotent; 409 on insufficient capacity)
- `GET /issues`, `POST /issues` `{issueNumber,locationId,lines:[{productId,quantity}],idempotencyKey,note}` → atomically deducts and confirms
- `GET /adjustments`, `POST /adjustments` `{productId,locationId,quantityDelta,reason,idempotencyKey}` → signed delta; 409 if negative stock or over capacity
- `GET /transactions` (optional `productId`, `locationId`, `type`)
- `POST /reversals/{transactionId}` `{reason,idempotencyKey}` → new REVERSAL transaction with opposite delta
- `POST /sales-deductions` `{orderId,orderNumber,lines:[{productId,locationId,quantity}],idempotencyKey}` → `{orderId,status,deducted}` (idempotent)
- `GET /sales-deductions/{orderId}` → deduction record (used by sales reconciliation)
- `GET /outbox/status` → `{pending,failed,published}` (reliability evidence)

## Sales-order service (`/api/orders`)
- `GET /`, `GET /{id}`
- `POST /` `{orderNumber,customerReference,lines:[{productId,locationId,quantity,unitPrice}],idempotencyKey}` → 201 DRAFT (validates product, location and availability)
- `POST /{id}/confirm` → CONFIRMED (direct stock deduction; idempotent; 409 insufficient stock)
- `POST /{id}/cancel` → CANCELLED (DRAFT/FAILED only)
- `GET /reconciliation/pending` → orders awaiting resolution
- `GET /outbox/status` → `{pending,failed,published}` (reliability evidence)

## Reporting service (`/api/reports`)
- `GET /movements` → inventory movement events consumed
- `GET /summary` → per (product,location) totals from events
- `GET /sales` → confirmed sales orders from events
- `GET /consumer/status` → `{processedEvents,dlqPending}` (from RabbitMQ management API)
- `GET /reconciliation` → compares event-derived net balances with live inventory balances

## Common status codes
200/201 success, 400 validation, 404 not found, 409 business conflict (negative stock, capacity, immutable, duplicate number), 502/504 upstream failure with bounded retry.
