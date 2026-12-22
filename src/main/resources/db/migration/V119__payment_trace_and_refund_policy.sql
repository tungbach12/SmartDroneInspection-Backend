-- Keep live rules independent of audit retention. Preserve the most recent saved policy.
CREATE TABLE payment_policies (
 singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton),
 refund_days int NOT NULL CHECK(refund_days BETWEEN 1 AND 365),
 revision uuid, advance_days int NOT NULL, plan_days int NOT NULL, restriction_days int NOT NULL
);
INSERT INTO payment_policies(refund_days,revision,advance_days,plan_days,restriction_days)
SELECT coalesce((SELECT (safe_metadata->>'days')::int FROM audit_events WHERE action='MF4_REFUND_WINDOW'
 ORDER BY created_at DESC LIMIT 1),7), p.id, coalesce((p.safe_metadata->>'advanceDays')::int,0),
 coalesce((p.safe_metadata->>'planDays')::int,15),coalesce((p.safe_metadata->>'restrictionDays')::int,30)
FROM (SELECT 1) seed LEFT JOIN (SELECT * FROM audit_events WHERE action='MF4_PAYMENT_POLICY'
 AND aggregate_type='PAYMENT_POLICY' ORDER BY created_at DESC,id DESC LIMIT 1) p ON true;
CREATE TABLE payment_reminder_rules (
 day_offset int PRIMARY KEY CHECK(day_offset BETWEEN -365 AND 365),
 enabled boolean NOT NULL, roles jsonb NOT NULL CHECK(jsonb_array_length(roles)>0)
);
INSERT INTO payment_reminder_rules
SELECT (r->>'offset')::int,(r->>'enabled')::boolean,r->'roles'
FROM payment_policies p JOIN audit_events a ON a.id=p.revision
CROSS JOIN LATERAL jsonb_array_elements(a.safe_metadata->'reminders') r;
INSERT INTO payment_reminder_rules
SELECT * FROM (VALUES (-3,true,'["CUSTOMER"]'::jsonb),(-1,true,'["CUSTOMER"]'::jsonb),
 (0,true,'["CUSTOMER"]'::jsonb),(1,true,'["CUSTOMER","MANAGER"]'::jsonb),
 (3,true,'["CUSTOMER","MANAGER"]'::jsonb),(7,true,'["MANAGER"]'::jsonb),
 (15,true,'["MANAGER","ADMIN"]'::jsonb),(30,true,'["MANAGER","ADMIN"]'::jsonb)) r
WHERE (SELECT revision IS NULL FROM payment_policies);

-- Never recalculate the historical split on invoices already priced.
ALTER TABLE service_invoices ADD COLUMN whole_vnd boolean NOT NULL DEFAULT true;
UPDATE service_invoices SET whole_vnd=false WHERE total_price IS NOT NULL;

ALTER TABLE service_payments ADD COLUMN confirmed_by uuid REFERENCES users(id),
 ADD COLUMN captured_amount numeric(15,2) CHECK(captured_amount>=0),
 ADD COLUMN advance_recovered_at timestamptz, ADD COLUMN advance_recovered_amount numeric(15,2);
UPDATE service_payments p SET advance_recovered_at=p.payment_confirmed_at,
 advance_recovered_amount=i.advance_amount FROM inspector_payouts i
 WHERE p.occurrence_id=i.occurrence_id AND p.payment_status='PAID' AND i.advance_amount>0;
ALTER TABLE service_refunds ADD COLUMN approved_by uuid REFERENCES users(id), ADD COLUMN approved_at timestamptz;
UPDATE service_refunds r SET approved_by=a.actor_user_id,approved_at=a.created_at
 FROM audit_events a WHERE a.aggregate_id=r.id AND a.action='MF4_REFUND_APPROVED';
ALTER TABLE inspector_payouts ADD COLUMN recipient_bank text, ADD COLUMN recipient_number text,
 ADD COLUMN recipient_holder text, ADD COLUMN transfer_method text;

-- Preserve historic transfers even where their original reference was reused.
CREATE TABLE finance_references (
 provider text NOT NULL, reference text NOT NULL, subject_id uuid NOT NULL,
 PRIMARY KEY(provider,reference)
);
INSERT INTO finance_references
SELECT upper(coalesce(payment_method,'MANUAL_WIRE')),lower(btrim(payment_reference)),occurrence_id
 FROM service_payments WHERE payment_status='PAID' AND payment_reference IS NOT NULL
UNION ALL SELECT upper(deposit_method),lower(btrim(deposit_reference)),request_id FROM service_request_deposits
 WHERE deposit_status='PAID' AND deposit_reference IS NOT NULL AND deposit_method IS NOT NULL
UNION ALL SELECT CASE WHEN payout_order_code IS NOT NULL THEN 'SEPAY' ELSE 'MANUAL_WIRE' END,
 lower(btrim(payout_reference)),occurrence_id FROM inspector_payouts WHERE payout_status='PAID' AND payout_reference IS NOT NULL
UNION ALL SELECT 'MANUAL_WIRE',lower(btrim(refund_reference)),id FROM service_refunds
 WHERE refund_status='COMPLETED' AND refund_reference IS NOT NULL
ON CONFLICT DO NOTHING;

CREATE TABLE finance_transfer_proofs (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), occurrence_id uuid NOT NULL REFERENCES service_request_occurrences(id),
 kind text NOT NULL CHECK(kind IN ('REFUND','PAYOUT')), reference text NOT NULL,
 bank text NOT NULL, account_number text NOT NULL, holder text NOT NULL,
 transferred_at timestamptz NOT NULL, recorded_at timestamptz NOT NULL, actor uuid NOT NULL REFERENCES users(id),
 media_type text NOT NULL, content bytea NOT NULL, checksum text NOT NULL, UNIQUE(kind,reference)
);
CREATE INDEX ix_finance_proof_occ ON finance_transfer_proofs(occurrence_id);
CREATE TABLE finance_events (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, occurrence_id uuid NOT NULL REFERENCES service_request_occurrences(id) ON DELETE CASCADE,
 kind text NOT NULL, at_time timestamptz NOT NULL, actor uuid, amount numeric(15,2), reference text, note text
);
CREATE INDEX ix_finance_timeline ON finance_events(occurrence_id,at_time);

-- Record state transitions in the same transaction as the business row.
CREATE FUNCTION mf4_payment_history() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE oid_value uuid; source text; ref text; subject uuid;
BEGIN
 IF TG_TABLE_NAME='service_request_deposits' THEN
   IF NEW.deposit_status='PAID' AND OLD.deposit_status IS DISTINCT FROM 'PAID' THEN
     source:=NEW.deposit_method; ref:=NEW.deposit_reference; subject:=NEW.request_id;
   END IF;
 ELSIF TG_TABLE_NAME='service_payments' THEN
   subject:=NEW.occurrence_id;
   IF NEW.gateway_order_code IS DISTINCT FROM OLD.gateway_order_code THEN
     INSERT INTO finance_events(occurrence_id,kind,at_time,reference)
     VALUES(subject,CASE WHEN NEW.gateway_order_code IS NULL THEN 'ORDER_CANCELLED' ELSE 'ORDER_OPENED' END,
       NEW.updated_at,coalesce(NEW.gateway_order_code,OLD.gateway_order_code)::text);
   END IF;
   IF NEW.payment_status='PAID' AND OLD.payment_status IS DISTINCT FROM 'PAID' THEN
     source:=coalesce(NEW.payment_method,'MANUAL_WIRE'); ref:=NEW.payment_reference;
   END IF;
 ELSIF TG_TABLE_NAME='inspector_payouts' THEN
   subject:=NEW.occurrence_id;
   IF NEW.payout_status='PAID' AND OLD.payout_status IS DISTINCT FROM 'PAID' THEN
     source:=coalesce(NEW.transfer_method,'MANUAL_WIRE'); ref:=NEW.payout_reference;
   END IF;
   IF NEW.payout_held_for_refund IS DISTINCT FROM OLD.payout_held_for_refund AND TG_OP='UPDATE' THEN
     INSERT INTO finance_events(occurrence_id,kind,at_time)
     VALUES(subject,CASE WHEN NEW.payout_held_for_refund THEN 'PAYOUT_HELD' ELSE 'HOLD_RELEASED' END,NEW.updated_at);
   END IF;
 ELSE
   IF NEW.refund_status='COMPLETED' AND OLD.refund_status IS DISTINCT FROM 'COMPLETED' THEN
     source:='MANUAL_WIRE'; ref:=NEW.refund_reference; subject:=NEW.id;
   END IF;
 END IF;
 IF ref IS NOT NULL AND source IS NOT NULL THEN
   INSERT INTO finance_references VALUES(upper(source),lower(btrim(ref)),subject);
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER mf4_payment AFTER INSERT OR UPDATE ON service_payments FOR EACH ROW EXECUTE FUNCTION mf4_payment_history();
CREATE TRIGGER mf4_deposit AFTER INSERT OR UPDATE ON service_request_deposits FOR EACH ROW EXECUTE FUNCTION mf4_payment_history();
CREATE TRIGGER mf4_payout AFTER INSERT OR UPDATE ON inspector_payouts FOR EACH ROW EXECUTE FUNCTION mf4_payment_history();
CREATE TRIGGER mf4_refund AFTER INSERT OR UPDATE ON service_refunds FOR EACH ROW EXECUTE FUNCTION mf4_payment_history();
