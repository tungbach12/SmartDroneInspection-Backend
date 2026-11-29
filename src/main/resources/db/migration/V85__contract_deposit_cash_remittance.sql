ALTER TABLE service_requests
    ADD COLUMN deposit_remittance_status varchar(32) NOT NULL DEFAULT 'NOT_REQUIRED',
    ADD COLUMN deposit_remittance_reference varchar(255),
    ADD COLUMN deposit_remittance_note varchar(500),
    ADD COLUMN deposit_remittance_object_key varchar(1000),
    ADD COLUMN deposit_remittance_file_name varchar(255),
    ADD COLUMN deposit_remittance_content_type varchar(128),
    ADD COLUMN deposit_remittance_size_bytes bigint,
    ADD COLUMN deposit_remittance_checksum varchar(128),
    ADD COLUMN deposit_remittance_submitted_at timestamptz,
    ADD COLUMN deposit_remittance_submitted_by_user_id uuid,
    ADD COLUMN deposit_remittance_reviewed_at timestamptz,
    ADD COLUMN deposit_remittance_reviewed_by_user_id uuid,
    ADD COLUMN deposit_remittance_rejection_reason varchar(500);

ALTER TABLE service_requests
    ADD CONSTRAINT ck_service_requests_deposit_remittance_status
        CHECK (deposit_remittance_status IN (
            'NOT_REQUIRED', 'PENDING_REMITTANCE', 'SUBMITTED', 'CONFIRMED', 'REJECTED'
        ));
