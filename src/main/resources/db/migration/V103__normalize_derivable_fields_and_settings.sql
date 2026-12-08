-- Tier 2 normalization: eliminate query-derivable flags and duplicated fields,
-- standardize gateway naming, and enforce singleton invariants on config tables.

CREATE FUNCTION enforce_sr_partner_message_body_or_attachment() RETURNS trigger
    LANGUAGE plpgsql
AS $$
DECLARE
    target_message_id UUID;
    target_body TEXT;
BEGIN
    IF TG_TABLE_NAME = 'service_request_partner_messages' THEN
        target_message_id := COALESCE(NEW.id, OLD.id);
    ELSE
        target_message_id := COALESCE(NEW.message_id, OLD.message_id);
    END IF;
    SELECT body INTO target_body
      FROM service_request_partner_messages
      WHERE id = target_message_id;

    IF FOUND
       AND length(btrim(target_body)) = 0
       AND NOT EXISTS (
           SELECT 1
             FROM service_request_partner_message_attachments
             WHERE message_id = target_message_id
       ) THEN
        RAISE EXCEPTION 'A service request partner message requires text or at least one attachment'
            USING ERRCODE = '23514', CONSTRAINT = 'ck_sr_partner_messages_body_or_attachment';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER ck_sr_partner_messages_body_or_attachment
    AFTER INSERT OR UPDATE ON service_request_partner_messages
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_sr_partner_message_body_or_attachment();

CREATE CONSTRAINT TRIGGER ck_sr_partner_msg_attachments_body_or_text
    AFTER INSERT OR DELETE ON service_request_partner_message_attachments
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_sr_partner_message_body_or_attachment();

CREATE FUNCTION enforce_inspection_message_body_or_attachment() RETURNS trigger
    LANGUAGE plpgsql
AS $$
DECLARE
    target_message_id UUID;
    target_body TEXT;
BEGIN
    IF TG_TABLE_NAME = 'inspection_messages' THEN
        target_message_id := COALESCE(NEW.id, OLD.id);
    ELSE
        target_message_id := COALESCE(NEW.message_id, OLD.message_id);
    END IF;
    SELECT body INTO target_body
      FROM inspection_messages
      WHERE id = target_message_id;

    IF FOUND
       AND length(btrim(target_body)) = 0
       AND NOT EXISTS (
           SELECT 1
             FROM inspection_message_attachments
             WHERE message_id = target_message_id
       ) THEN
        RAISE EXCEPTION 'An inspection message requires text or at least one attachment'
            USING ERRCODE = '23514', CONSTRAINT = 'ck_inspection_messages_body_or_attachment';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER ck_inspection_messages_body_or_attachment
    AFTER INSERT OR UPDATE ON inspection_messages
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_inspection_message_body_or_attachment();

CREATE CONSTRAINT TRIGGER ck_inspection_message_attachments_body_or_text
    AFTER INSERT OR DELETE ON inspection_message_attachments
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION enforce_inspection_message_body_or_attachment();

ALTER TABLE service_request_partner_messages
    DROP COLUMN has_attachments;

ALTER TABLE inspection_messages
    DROP COLUMN has_attachments;

UPDATE drones
SET document_files = COALESCE(document_files, '{}'::jsonb) || jsonb_build_object('REGISTRATION', registration_file_key)
WHERE registration_file_key IS NOT NULL
  AND btrim(registration_file_key) <> ''
  AND (document_files IS NULL OR NULLIF(btrim(document_files ->> 'REGISTRATION'), '') IS NULL);

ALTER TABLE drones
    DROP COLUMN registration_file_key;

UPDATE drone_registration_applications
SET document_files = COALESCE(document_files, '{}'::jsonb) || jsonb_build_object('REGISTRATION', registration_file_key)
WHERE registration_file_key IS NOT NULL
  AND btrim(registration_file_key) <> ''
  AND (document_files IS NULL OR NULLIF(btrim(document_files ->> 'REGISTRATION'), '') IS NULL);

ALTER TABLE drone_registration_applications
    DROP COLUMN registration_file_key;

ALTER TABLE assets
    ADD COLUMN location_label character varying(500);

UPDATE assets
SET location_label = LEFT(
    COALESCE(
        NULLIF(btrim(location ->> 'label'), ''),
        NULLIF(btrim(location ->> 'address'), ''),
        CASE
            WHEN jsonb_typeof(location) = 'string' THEN NULLIF(btrim(location #>> '{}'), '')
            ELSE NULL
        END,
        ''
    ),
    500
);

ALTER TABLE assets
    ALTER COLUMN location_label SET NOT NULL,
    DROP COLUMN location;

ALTER TABLE service_requests
    DROP COLUMN created_by_user_id;

ALTER TABLE service_payments
    RENAME COLUMN payos_order_code TO gateway_order_code;

ALTER TABLE service_payments
    RENAME CONSTRAINT service_payments_payos_order_code_key TO uq_service_payments_gateway_order_code;

ALTER TABLE platform_ai_settings
    RENAME COLUMN updated_by TO updated_by_user_id;

ALTER TABLE platform_ai_settings
    RENAME CONSTRAINT platform_ai_settings_updated_by_fkey TO platform_ai_settings_updated_by_user_id_fkey;

CREATE UNIQUE INDEX uq_inspection_finance_settings_singleton
    ON inspection_finance_settings ((1));

CREATE UNIQUE INDEX uq_platform_operations_settings_singleton
    ON platform_operations_settings ((1));

CREATE UNIQUE INDEX uq_platform_media_settings_singleton
    ON platform_media_settings ((1));
