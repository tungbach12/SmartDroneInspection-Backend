-- Deactivate legacy non-building categories while preserving foreign keys on historical assets.
UPDATE asset_categories
SET active = FALSE
WHERE code IN ('BRIDGE', 'BRIDGE-UI-TEST', 'ENERGY')
  AND active = TRUE;
