-- Tier 3 structural normalization:
--   1. Split contract deposits out of service_requests into 1:1 service_request_deposits and drop retired
--      cash deposit remittance & unused deposit receipt columns.
--   2. Replace comma-separated users.roles string with typed single role column.
--   3. Rename historical_finding_cases.organization_id to owner_customer_id for semantic accuracy.

CREATE TABLE service_request_deposits (
    request_id uuid PRIMARY KEY REFERENCES service_requests(id) ON DELETE CASCADE,
    deposit_rate numeric(5,2) NOT NULL DEFAULT 30.00,
    deposit_status character varying(24) NOT NULL DEFAULT 'PENDING',
    deposit_amount numeric(15,2),
    deposit_method character varying(30),
    deposit_order_code bigint,
    deposit_reference character varying(255),
    deposit_note character varying(500),
    deposit_confirmed_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    row_version bigint NOT NULL DEFAULT 0,
    CONSTRAINT ck_service_request_deposits_rate CHECK (deposit_rate >= 0 AND deposit_rate <= 100),
    CONSTRAINT ck_service_request_deposits_status CHECK (deposit_status IN ('PENDING', 'PAID')),
    CONSTRAINT ck_service_request_deposits_amount CHECK (deposit_amount IS NULL OR deposit_amount >= 0),
    CONSTRAINT uq_service_request_deposits_order_code UNIQUE (deposit_order_code)
);

CREATE INDEX ix_service_request_deposits_status_confirmed
    ON service_request_deposits (deposit_status, deposit_confirmed_at DESC);

INSERT INTO service_request_deposits (
    request_id,
    deposit_rate,
    deposit_status,
    deposit_amount,
    deposit_method,
    deposit_order_code,
    deposit_reference,
    deposit_note,
    deposit_confirmed_at,
    created_at,
    updated_at
)
SELECT
    id,
    deposit_rate,
    deposit_status,
    deposit_amount,
    deposit_method,
    deposit_order_code,
    deposit_reference,
    deposit_note,
    deposit_confirmed_at,
    created_at,
    updated_at
FROM service_requests;

ALTER TABLE service_requests
    DROP CONSTRAINT IF EXISTS ck_service_requests_deposit_amount,
    DROP CONSTRAINT IF EXISTS ck_service_requests_deposit_rate,
    DROP CONSTRAINT IF EXISTS ck_service_requests_deposit_remittance_status,
    DROP CONSTRAINT IF EXISTS ck_service_requests_deposit_status,
    DROP CONSTRAINT IF EXISTS uq_service_requests_deposit_order_code,
    DROP COLUMN deposit_rate,
    DROP COLUMN deposit_status,
    DROP COLUMN deposit_amount,
    DROP COLUMN deposit_method,
    DROP COLUMN deposit_order_code,
    DROP COLUMN deposit_reference,
    DROP COLUMN deposit_note,
    DROP COLUMN deposit_receipt_object_key,
    DROP COLUMN deposit_receipt_file_name,
    DROP COLUMN deposit_receipt_content_type,
    DROP COLUMN deposit_receipt_size_bytes,
    DROP COLUMN deposit_receipt_checksum,
    DROP COLUMN deposit_confirmed_at,
    DROP COLUMN deposit_confirmed_by_user_id,
    DROP COLUMN deposit_remittance_status,
    DROP COLUMN deposit_remittance_reference,
    DROP COLUMN deposit_remittance_note,
    DROP COLUMN deposit_remittance_object_key,
    DROP COLUMN deposit_remittance_file_name,
    DROP COLUMN deposit_remittance_content_type,
    DROP COLUMN deposit_remittance_size_bytes,
    DROP COLUMN deposit_remittance_checksum,
    DROP COLUMN deposit_remittance_submitted_at,
    DROP COLUMN deposit_remittance_submitted_by_user_id,
    DROP COLUMN deposit_remittance_reviewed_at,
    DROP COLUMN deposit_remittance_reviewed_by_user_id,
    DROP COLUMN deposit_remittance_rejection_reason;

DROP INDEX IF EXISTS uq_service_requests_deposit_order_code;

ALTER TABLE users
    ADD COLUMN role character varying(32);

UPDATE users
SET role = NULLIF(upper(btrim(split_part(roles, ',', 1))), '');

ALTER TABLE users
    DROP CONSTRAINT IF EXISTS ck_users_roles,
    DROP COLUMN roles,
    ADD CONSTRAINT ck_users_role CHECK (role IS NULL OR role IN ('ADMIN', 'MANAGER', 'CUSTOMER', 'INSPECTOR'));

CREATE INDEX ix_users_role ON users USING btree (role);

ALTER TABLE historical_finding_cases
    RENAME COLUMN organization_id TO owner_customer_id;
