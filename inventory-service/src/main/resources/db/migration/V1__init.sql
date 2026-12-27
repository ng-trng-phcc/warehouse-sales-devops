CREATE TABLE stock_balances (
    product_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    quantity_on_hand INTEGER NOT NULL DEFAULT 0 CHECK (quantity_on_hand >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, location_id)
);

CREATE TABLE goods_receipts (
    id UUID PRIMARY KEY,
    receipt_number TEXT NOT NULL UNIQUE,
    supplier_id BIGINT NOT NULL,
    warehouse_id BIGINT,
    location_id BIGINT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('DRAFT','CONFIRMED')),
    expected_at TIMESTAMPTZ,
    idempotency_key TEXT UNIQUE,
    correlation_id TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmed_at TIMESTAMPTZ
);

CREATE TABLE goods_receipt_lines (
    id UUID PRIMARY KEY,
    receipt_id UUID NOT NULL REFERENCES goods_receipts(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_cost NUMERIC(12,2) NOT NULL DEFAULT 0
);

CREATE TABLE stock_issues (
    id UUID PRIMARY KEY,
    issue_number TEXT NOT NULL UNIQUE,
    location_id BIGINT NOT NULL,
    status TEXT NOT NULL DEFAULT 'CONFIRMED',
    idempotency_key TEXT UNIQUE,
    correlation_id TEXT,
    note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE stock_issue_lines (
    id UUID PRIMARY KEY,
    issue_id UUID NOT NULL REFERENCES stock_issues(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0)
);

CREATE TABLE adjustments (
    id UUID PRIMARY KEY,
    product_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    quantity_delta INTEGER NOT NULL CHECK (quantity_delta <> 0),
    reason TEXT NOT NULL,
    idempotency_key TEXT UNIQUE,
    correlation_id TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE inventory_transactions (
    id UUID PRIMARY KEY,
    type TEXT NOT NULL CHECK (type IN ('RECEIPT','ISSUE','ADJUSTMENT','REVERSAL','SALES_DEDUCTION')),
    reference_type TEXT NOT NULL,
    reference_id TEXT NOT NULL,
    product_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    quantity_delta INTEGER NOT NULL CHECK (quantity_delta <> 0),
    quantity_before INTEGER NOT NULL,
    quantity_after INTEGER NOT NULL CHECK (quantity_after >= 0),
    idempotency_key TEXT UNIQUE,
    correlation_id TEXT,
    note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_inv_tx_product_loc ON inventory_transactions(product_id, location_id, created_at);
CREATE INDEX idx_inv_tx_ref ON inventory_transactions(reference_type, reference_id);

CREATE FUNCTION prevent_inventory_transaction_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Confirmed inventory transactions are immutable';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER inventory_transactions_immutable
    BEFORE UPDATE OR DELETE ON inventory_transactions
    FOR EACH ROW EXECUTE FUNCTION prevent_inventory_transaction_mutation();

CREATE TABLE sales_deductions (
    order_id UUID PRIMARY KEY,
    order_number TEXT,
    idempotency_key TEXT UNIQUE NOT NULL,
    status TEXT NOT NULL,
    result JSONB,
    correlation_id TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    aggregate_type TEXT NOT NULL,
    aggregate_id TEXT NOT NULL,
    event_type TEXT NOT NULL,
    routing_key TEXT NOT NULL,
    payload JSONB NOT NULL,
    correlation_id TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    last_error TEXT
);
CREATE INDEX idx_outbox_pending ON outbox_events(created_at) WHERE published_at IS NULL;
