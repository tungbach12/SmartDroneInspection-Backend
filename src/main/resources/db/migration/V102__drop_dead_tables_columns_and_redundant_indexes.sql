-- Tier 1 cleanup: drop dead tables, dead columns, deprecated status, duplicate indexes,
-- and enforce missing foreign keys and unique attachment constraints.

INSERT INTO field_session_flights (
    field_session_id,
    inspection_id,
    flight_number,
    flight_date,
    telemetry_source,
    flight_duration_seconds,
    distance_flown_meters,
    max_altitude_meters,
    start_battery_percent,
    end_battery_percent,
    flight_final_state,
    flight_report_note,
    flight_trace_json,
    flight_video_evidence_id
)
SELECT
    t.field_session_id,
    fs.inspection_id,
    1,
    COALESCE(fs.session_date, (fs.started_at AT TIME ZONE 'UTC')::date, (fs.created_at AT TIME ZONE 'UTC')::date),
    t.telemetry_source,
    t.flight_duration_seconds,
    t.distance_flown_meters,
    t.max_altitude_meters,
    t.start_battery_percent,
    t.end_battery_percent,
    t.flight_final_state,
    t.flight_report_note,
    t.flight_trace_json,
    t.flight_video_evidence_id
FROM field_session_telemetry t
JOIN field_sessions fs ON fs.id = t.field_session_id
WHERE NOT EXISTS (
    SELECT 1 FROM field_session_flights f WHERE f.field_session_id = t.field_session_id
);

DROP TABLE IF EXISTS field_session_telemetry CASCADE;
DROP TABLE IF EXISTS prospective_customer_registrations CASCADE;

ALTER TABLE assets
    DROP COLUMN IF EXISTS technical_profile;

ALTER TABLE service_payments
    DROP CONSTRAINT IF EXISTS ck_service_payments_deposit_status,
    DROP CONSTRAINT IF EXISTS service_payments_deposit_order_code_key,
    DROP COLUMN IF EXISTS deposit_rate,
    DROP COLUMN IF EXISTS deposit_amount,
    DROP COLUMN IF EXISTS balance_amount,
    DROP COLUMN IF EXISTS deposit_status,
    DROP COLUMN IF EXISTS deposit_order_code,
    DROP COLUMN IF EXISTS deposit_payment_method,
    DROP COLUMN IF EXISTS deposit_payment_reference,
    DROP COLUMN IF EXISTS deposit_paid_at;

ALTER TABLE service_request_quotes
    DROP CONSTRAINT IF EXISTS fk_service_request_quotes_inspector,
    DROP CONSTRAINT IF EXISTS fk_service_request_quotes_drone,
    DROP COLUMN IF EXISTS inspector_id,
    DROP COLUMN IF EXISTS drone_id;

ALTER TABLE checklist_templates
    DROP COLUMN IF EXISTS details,
    DROP COLUMN IF EXISTS details_vi,
    DROP COLUMN IF EXISTS reference_threshold;

UPDATE field_sessions
SET status = 'PLANNED'
WHERE status = 'POSTPONED';

ALTER TABLE field_sessions
    DROP CONSTRAINT IF EXISTS ck_field_sessions_status;
ALTER TABLE field_sessions
    ADD CONSTRAINT ck_field_sessions_status
    CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'FIELD_COMPLETED', 'ABORTED'));

DROP INDEX IF EXISTS ix_field_session_flights_session;
DROP INDEX IF EXISTS ix_service_requests_owner_customer;
DROP INDEX IF EXISTS ix_auth_sessions_user;
DROP INDEX IF EXISTS ix_drones_owner_customer;
DROP INDEX IF EXISTS uq_drones_inspector_serial;
DROP INDEX IF EXISTS uq_drones_owner_customer_serial;

ALTER TABLE service_requests
    ADD CONSTRAINT service_requests_asset_id_fkey
    FOREIGN KEY (asset_id) REFERENCES assets(id) ON DELETE RESTRICT;

ALTER TABLE platform_ai_settings
    ADD CONSTRAINT platform_ai_settings_updated_by_fkey
    FOREIGN KEY (updated_by) REFERENCES users(id) ON DELETE SET NULL;

ALTER TABLE flight_airspace_violations
    ADD CONSTRAINT flight_airspace_violations_acknowledged_by_user_id_fkey
    FOREIGN KEY (acknowledged_by_user_id) REFERENCES users(id) ON DELETE SET NULL;

ALTER TABLE service_request_partner_message_attachments
    ADD CONSTRAINT service_request_partner_message_attachments_object_key_key
    UNIQUE (object_key);

ALTER TABLE inspection_message_attachments
    ADD CONSTRAINT inspection_message_attachments_object_key_key
    UNIQUE (object_key);
