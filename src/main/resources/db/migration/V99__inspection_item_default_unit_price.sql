-- Allow Admin to configure a default VND unit price on each category inspection item.
ALTER TABLE inspection_items
    ADD COLUMN IF NOT EXISTS default_unit_price_vnd NUMERIC(15, 2) NULL
    CHECK (default_unit_price_vnd IS NULL OR default_unit_price_vnd >= 0);

-- Seed sensible baseline VND defaults for standard building checkpoints when unset.
UPDATE inspection_items ii
SET default_unit_price_vnd = CASE
    WHEN ii.sort_order = 1 THEN 2500000.00
    WHEN ii.sort_order = 2 THEN 2000000.00
    WHEN ii.sort_order = 3 THEN 1800000.00
    WHEN ii.sort_order = 4 THEN 1500000.00
    WHEN ii.sort_order = 5 THEN 1500000.00
    ELSE 1200000.00
END
FROM asset_categories c
WHERE ii.category_id = c.id
  AND c.active = TRUE
  AND c.code IN (
    'HIGH_RISE_OFFICE',
    'RESIDENTIAL_TOWER',
    'COMMERCIAL_MALL',
    'INDUSTRIAL_FACTORY',
    'HOTEL_HOSPITAL_COMPLEX',
    'TELECOM_ROOFTOP_TOWER',
    'BUILDING'
  )
  AND ii.default_unit_price_vnd IS NULL;
