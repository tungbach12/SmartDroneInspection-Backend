-- V94: Support multi-building service requests (1 request -> N assets -> N*cycles occurrences)
--      and itemized per-checkpoint quote line items.

CREATE TABLE IF NOT EXISTS service_request_assets (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES service_requests(id) ON DELETE CASCADE,
    asset_id UUID NOT NULL REFERENCES assets(id),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_service_request_assets_req_asset UNIQUE (request_id, asset_id)
);

CREATE INDEX IF NOT EXISTS ix_service_request_assets_req
    ON service_request_assets (request_id, sort_order ASC);

ALTER TABLE service_request_occurrences
    ADD COLUMN IF NOT EXISTS asset_id UUID REFERENCES assets(id);

INSERT INTO service_request_assets (id, request_id, asset_id, sort_order, created_at)
SELECT id, id, asset_id, 0, created_at
FROM service_requests
WHERE asset_id IS NOT NULL
ON CONFLICT (request_id, asset_id) DO NOTHING;

UPDATE service_request_occurrences o
SET asset_id = r.asset_id
FROM service_requests r
WHERE o.request_id = r.id
  AND o.asset_id IS NULL;

CREATE TABLE IF NOT EXISTS service_request_quote_items (
    id UUID PRIMARY KEY,
    quote_id UUID NOT NULL REFERENCES service_request_quotes(id) ON DELETE CASCADE,
    item_label VARCHAR(200) NOT NULL,
    unit_price_vnd NUMERIC(15, 2) NOT NULL CHECK (unit_price_vnd > 0),
    quantity INTEGER NOT NULL DEFAULT 1 CHECK (quantity >= 1),
    sort_order INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS ix_service_request_quote_items_quote
    ON service_request_quote_items (quote_id, sort_order ASC);
