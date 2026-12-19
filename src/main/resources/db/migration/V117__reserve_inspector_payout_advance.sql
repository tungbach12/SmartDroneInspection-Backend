ALTER TABLE inspector_payouts
    ADD COLUMN advance_reservation_id UUID,
    ADD COLUMN advance_reserved_amount NUMERIC(15,2),
    ADD CONSTRAINT ck_inspector_payout_advance_reservation CHECK (
        (advance_reservation_id IS NULL AND advance_reserved_amount IS NULL)
        OR (advance_reservation_id IS NOT NULL AND advance_reserved_amount IS NOT NULL
            AND advance_reserved_amount > 0 AND advance_amount IS NULL
            AND payout_order_code IS NULL AND payout_status <> 'PAID')
    );
