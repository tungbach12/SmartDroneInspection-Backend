INSERT INTO inspector_payouts (
    occurrence_id,
    inspector_id,
    payout_status,
    payout_held_for_refund,
    created_at,
    updated_at,
    row_version
)
SELECT
    o.id,
    o.inspector_id,
    CASE
        WHEN pay.payment_status = 'PAID'
             AND o.inspector_id IS NOT NULL
             AND NOT EXISTS (
                 SELECT 1
                 FROM service_refunds r
                 WHERE r.occurrence_id = o.id
                   AND (
                       r.refund_status = 'INITIATED'
                       OR (r.refund_status = 'COMPLETED' AND r.inspector_payout_reduction IS NULL)
                   )
             )
        THEN 'ELIGIBLE'
        ELSE 'PENDING'
    END,
    EXISTS (
        SELECT 1
        FROM service_refunds r
        WHERE r.occurrence_id = o.id
          AND (
              r.refund_status = 'INITIATED'
              OR (r.refund_status = 'COMPLETED' AND r.inspector_payout_reduction IS NULL)
          )
    ),
    COALESCE(o.created_at, CURRENT_TIMESTAMP),
    CURRENT_TIMESTAMP,
    0
FROM service_request_occurrences o
JOIN service_invoices inv ON inv.occurrence_id = o.id
LEFT JOIN service_payments pay ON pay.occurrence_id = o.id
WHERE NOT EXISTS (
    SELECT 1
    FROM inspector_payouts p
    WHERE p.occurrence_id = o.id
)
ON CONFLICT (occurrence_id) DO NOTHING;
