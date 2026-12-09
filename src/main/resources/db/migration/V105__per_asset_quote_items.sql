-- Support per-asset quote line items and dimension/unit labels for multi-building quotes.

ALTER TABLE service_request_quote_items
    ADD COLUMN IF NOT EXISTS asset_id UUID REFERENCES assets(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS unit_label VARCHAR(40);

CREATE INDEX IF NOT EXISTS ix_service_request_quote_items_quote_asset
    ON service_request_quote_items (quote_id, asset_id, sort_order ASC);
