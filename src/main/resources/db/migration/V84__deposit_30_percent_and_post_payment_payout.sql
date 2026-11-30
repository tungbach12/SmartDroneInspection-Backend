ALTER TABLE service_payments
    ADD COLUMN deposit_rate numeric(5, 2) NOT NULL DEFAULT 30.00,
    ADD COLUMN deposit_amount numeric(15, 2),
    ADD COLUMN balance_amount numeric(15, 2),
    ADD COLUMN deposit_status varchar(24) NOT NULL DEFAULT 'UNPAID',
    ADD COLUMN deposit_order_code bigint UNIQUE,
    ADD COLUMN deposit_payment_method varchar(30),
    ADD COLUMN deposit_payment_reference varchar(255),
    ADD COLUMN deposit_paid_at timestamp with time zone;

ALTER TABLE service_payments
    ADD CONSTRAINT ck_service_payments_deposit_status
        CHECK (deposit_status IN ('UNPAID', 'PAID'));

UPDATE service_payments sp
SET deposit_amount = ROUND(si.total_price * 0.30, 2),
    balance_amount = si.total_price - ROUND(si.total_price * 0.30, 2),
    deposit_status = CASE WHEN sp.payment_status = 'PAID' THEN 'PAID' ELSE 'UNPAID' END,
    deposit_paid_at = CASE WHEN sp.payment_status = 'PAID' THEN sp.payment_confirmed_at ELSE NULL END
FROM service_invoices si
WHERE si.occurrence_id = sp.occurrence_id
  AND si.total_price IS NOT NULL;
