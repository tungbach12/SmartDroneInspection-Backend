ALTER TABLE inspection_finance_settings
    ADD COLUMN payment_due_days INTEGER,
    ADD CONSTRAINT chk_inspection_finance_payment_due_days
        CHECK (payment_due_days BETWEEN 1 AND 365);
