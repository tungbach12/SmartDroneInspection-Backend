-- Add default pricing unit basis to inspection catalog items (defaults to FIXED for existing fixed-price items).

ALTER TABLE inspection_items
    ADD COLUMN IF NOT EXISTS default_unit_basis VARCHAR(32) NOT NULL DEFAULT 'FIXED';

ALTER TABLE inspection_items
    DROP CONSTRAINT IF EXISTS chk_inspection_items_default_unit_basis;

ALTER TABLE inspection_items
    ADD CONSTRAINT chk_inspection_items_default_unit_basis
    CHECK (default_unit_basis IN ('FIXED', 'AREA_M2', 'AREA_BLOCK_100', 'HEIGHT_M'));
