UPDATE inspector_payouts p
SET payout_held_for_refund = false,
    payout_status = CASE
        WHEN p.payout_status = 'PENDING'
             AND p.inspector_id IS NOT NULL
             AND EXISTS (
                 SELECT 1
                 FROM service_payments sp
                 WHERE sp.occurrence_id = p.occurrence_id
                   AND sp.payment_status = 'PAID'
             )
        THEN 'ELIGIBLE'
        ELSE p.payout_status
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE p.payout_held_for_refund = true;
