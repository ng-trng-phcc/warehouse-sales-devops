CREATE TABLE processed_events (
    event_id UUID PRIMARY KEY,
    event_type TEXT NOT NULL,
    correlation_id TEXT,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE inventory_movements (
    event_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    movement_type TEXT NOT NULL,
    product_id BIGINT,
    location_id BIGINT,
    warehouse_id BIGINT,
    supplier_id BIGINT,
    order_id UUID,
    quantity_delta INTEGER NOT NULL,
    correlation_id TEXT,
    PRIMARY KEY (event_id, movement_type)
);
CREATE INDEX idx_movements_product_loc ON inventory_movements(product_id, location_id, occurred_at);

CREATE TABLE stock_summaries (
    product_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    total_received INTEGER NOT NULL DEFAULT 0,
    total_issued INTEGER NOT NULL DEFAULT 0,
    total_adjusted INTEGER NOT NULL DEFAULT 0,
    total_deducted INTEGER NOT NULL DEFAULT 0,
    net_change INTEGER NOT NULL DEFAULT 0,
    last_updated TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, location_id)
);

CREATE TABLE sales_order_summaries (
    order_id UUID PRIMARY KEY,
    order_number TEXT NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL,
    line_count INTEGER NOT NULL,
    confirmed_at TIMESTAMPTZ NOT NULL,
    correlation_id TEXT
);
