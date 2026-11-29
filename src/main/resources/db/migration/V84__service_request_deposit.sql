ALTER TABLE inspection_finance_settings
    ADD COLUMN deposit_rate numeric(5, 2) NOT NULL DEFAULT 30.00;

ALTER TABLE inspection_finance_settings
    ADD CONSTRAINT ck_inspection_finance_settings_deposit_rate
        CHECK (deposit_rate >= 0 AND deposit_rate <= 100);

ALTER TABLE service_requests
    ADD COLUMN deposit_rate numeric(5, 2) NOT NULL DEFAULT 30.00,
    ADD COLUMN deposit_status varchar(24) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN deposit_amount numeric(15, 2),
    ADD COLUMN deposit_method varchar(30),
    ADD COLUMN deposit_order_code bigint,
    ADD COLUMN deposit_reference varchar(255),
    ADD COLUMN deposit_note varchar(500),
    ADD COLUMN deposit_receipt_object_key varchar(1000),
    ADD COLUMN deposit_receipt_file_name varchar(255),
    ADD COLUMN deposit_receipt_content_type varchar(128),
    ADD COLUMN deposit_receipt_size_bytes bigint,
    ADD COLUMN deposit_receipt_checksum varchar(128),
    ADD COLUMN deposit_confirmed_at timestamptz,
    ADD COLUMN deposit_confirmed_by_user_id uuid;

ALTER TABLE service_requests
    ADD CONSTRAINT uq_service_requests_deposit_order_code UNIQUE (deposit_order_code),
    ADD CONSTRAINT ck_service_requests_deposit_rate
        CHECK (deposit_rate >= 0 AND deposit_rate <= 100),
    ADD CONSTRAINT ck_service_requests_deposit_status
        CHECK (deposit_status IN ('PENDING', 'PAID')),
    ADD CONSTRAINT ck_service_requests_deposit_amount
        CHECK (deposit_amount IS NULL OR deposit_amount >= 0);

ALTER TABLE service_request_occurrences
    ADD COLUMN deposit_allocated_amount numeric(15, 2);

ALTER TABLE service_request_occurrences
    ADD CONSTRAINT ck_service_request_occurrences_deposit_allocated
        CHECK (deposit_allocated_amount IS NULL OR deposit_allocated_amount >= 0);
