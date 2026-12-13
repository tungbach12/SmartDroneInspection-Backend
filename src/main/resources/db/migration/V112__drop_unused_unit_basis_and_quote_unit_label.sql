-- Remove obsolete unit-basis pricing on catalog items and free-text unit labels on quote lines
-- now that catalog prices act as suggested item rates and quotes price each checkpoint directly.

ALTER TABLE inspection_items
    DROP CONSTRAINT IF EXISTS chk_inspection_items_default_unit_basis,
    DROP COLUMN IF EXISTS default_unit_basis;

ALTER TABLE service_request_quote_items
    DROP COLUMN IF EXISTS unit_label;
