-- Backfill default VND unit prices on any unpriced category inspection items and seed demo OPEN
-- building service requests when the seeded building assets exist in the database.

UPDATE inspection_items
SET default_unit_price_vnd = CASE
    WHEN sort_order = 1 THEN 2500000.00
    WHEN sort_order = 2 THEN 2000000.00
    WHEN sort_order = 3 THEN 1800000.00
    WHEN sort_order = 4 THEN 1500000.00
    WHEN sort_order = 5 THEN 1500000.00
    ELSE 1200000.00
END
WHERE default_unit_price_vnd IS NULL;

-- Seed OPEN High-Rise Office request (suggested checkpoints come from the building asset & Admin catalog)
INSERT INTO service_requests (
    id,
    asset_id,
    created_by_user_id,
    description,
    requested_from,
    requested_until,
    timezone,
    window_start,
    window_end,
    request_type,
    status,
    owner_customer_id,
    assigned_manager_id,
    manager_assigned_at,
    manager_assigned_by_user_id,
    inspection_items,
    created_at,
    updated_at
)
SELECT
    'b0000000-0000-4000-8000-000000000101',
    a.id,
    cust.id,
    'Tháp Tài chính Bến Thành Center · Kiểm định vách kính & MEP đỉnh mái',
    DATE '2027-01-15',
    DATE '2027-01-15',
    'Asia/Ho_Chi_Minh',
    TIME '08:00:00',
    TIME '17:00:00',
    'ONE_TIME',
    'OPEN',
    a.owner_customer_id,
    mgr.id,
    CURRENT_TIMESTAMP,
    mgr.id,
    '[]'::jsonb,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
FROM assets a
JOIN users cust ON cust.email = 'primary+customer@test.com'
JOIN users mgr ON mgr.email = 'primary+manager1@test.com'
WHERE a.id = 'dbb7fd71-729a-4978-a8a2-1f93e0c3588b'
  AND NOT EXISTS (
      SELECT 1 FROM service_requests WHERE id = 'b0000000-0000-4000-8000-000000000101'
  );

INSERT INTO service_request_assets (id, request_id, asset_id, sort_order)
SELECT
    'b0000000-0000-4000-8000-000000000101',
    sr.id,
    sr.asset_id,
    0
FROM service_requests sr
WHERE sr.id = 'b0000000-0000-4000-8000-000000000101'
  AND NOT EXISTS (
      SELECT 1
      FROM service_request_assets
      WHERE request_id = 'b0000000-0000-4000-8000-000000000101'
  );

-- Seed OPEN Commercial Mall request with pre-selected checkpoints matching Admin pricing
INSERT INTO service_requests (
    id,
    asset_id,
    created_by_user_id,
    description,
    requested_from,
    requested_until,
    timezone,
    window_start,
    window_end,
    request_type,
    status,
    owner_customer_id,
    assigned_manager_id,
    manager_assigned_at,
    manager_assigned_by_user_id,
    inspection_items,
    created_at,
    updated_at
)
SELECT
    'b0000000-0000-4000-8000-000000000102',
    a.id,
    cust.id,
    'Trung tâm Thương mại Celadon Plaza · Kiểm định mái kính & mặt dựng',
    DATE '2027-01-18',
    DATE '2027-01-18',
    'Asia/Ho_Chi_Minh',
    TIME '08:00:00',
    TIME '17:00:00',
    'ONE_TIME',
    'OPEN',
    a.owner_customer_id,
    mgr.id,
    CURRENT_TIMESTAMP,
    mgr.id,
    a.inspection_items,
    CURRENT_TIMESTAMP - INTERVAL '1 minute',
    CURRENT_TIMESTAMP - INTERVAL '1 minute'
FROM assets a
JOIN users cust ON cust.email = 'primary+customer@test.com'
JOIN users mgr ON mgr.email = 'primary+manager1@test.com'
WHERE a.id = '4731496f-d419-4d0c-bc95-514360bb69ca'
  AND NOT EXISTS (
      SELECT 1 FROM service_requests WHERE id = 'b0000000-0000-4000-8000-000000000102'
  );

INSERT INTO service_request_assets (id, request_id, asset_id, sort_order)
SELECT
    'b0000000-0000-4000-8000-000000000102',
    sr.id,
    sr.asset_id,
    0
FROM service_requests sr
WHERE sr.id = 'b0000000-0000-4000-8000-000000000102'
  AND NOT EXISTS (
      SELECT 1
      FROM service_request_assets
      WHERE request_id = 'b0000000-0000-4000-8000-000000000102'
  );
