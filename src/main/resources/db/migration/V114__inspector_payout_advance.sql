ALTER TABLE inspector_payouts
    ADD COLUMN advance_amount NUMERIC(15,2),
    ADD COLUMN advance_reference VARCHAR(255),
    ADD COLUMN advance_reason VARCHAR(500),
    ADD COLUMN advance_recorded_at TIMESTAMPTZ,
    ADD COLUMN advance_recorded_by_user_id UUID REFERENCES users(id),
    ADD CONSTRAINT ck_inspector_payout_advance CHECK (
        (advance_amount IS NULL AND advance_reference IS NULL AND advance_reason IS NULL
            AND advance_recorded_at IS NULL AND advance_recorded_by_user_id IS NULL)
        OR (advance_amount IS NOT NULL AND advance_amount > 0 AND advance_reference IS NOT NULL
            AND advance_reason IS NOT NULL AND advance_recorded_at IS NOT NULL
            AND advance_recorded_by_user_id IS NOT NULL)
    );

CREATE UNIQUE INDEX uq_inspector_payout_advance_reference
    ON inspector_payouts (lower(advance_reference)) WHERE advance_reference IS NOT NULL;
