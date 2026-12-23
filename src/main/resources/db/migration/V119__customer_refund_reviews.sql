-- Keep the cancellation instant stable even when a request is subsequently edited.
ALTER TABLE service_requests ADD COLUMN refund_cancelled_at timestamptz;
CREATE TABLE refund_policy_versions (
 id bigserial PRIMARY KEY, effective_at timestamptz NOT NULL UNIQUE,
 created_at timestamptz NOT NULL, actor uuid, note varchar(500) NOT NULL,
 payment_days integer NOT NULL CHECK(payment_days BETWEEN 1 AND 365),
 deposit_days integer NOT NULL CHECK(deposit_days BETWEEN 1 AND 365),
 review_days integer NOT NULL CHECK(review_days BETWEEN 1 AND 365),
 payment_percent integer NOT NULL CHECK(payment_percent BETWEEN 0 AND 100),
 deposit_percent integer NOT NULL CHECK(deposit_percent BETWEEN 0 AND 100),
 ceiling bigint NOT NULL CHECK(ceiling >= 0), allow_partial boolean NOT NULL,
 allow_deposit boolean NOT NULL, alerts boolean NOT NULL
);
INSERT INTO refund_policy_versions(effective_at,created_at,note,payment_days,deposit_days,review_days,payment_percent,deposit_percent,ceiling,allow_partial,allow_deposit,alerts)
VALUES ('1970-01-01',now(),'Chính sách mặc định',7,7,3,100,100,0,true,true,true);

CREATE TABLE refund_requests (
 id uuid PRIMARY KEY, request_id uuid NOT NULL REFERENCES service_requests(id),
 occurrence_id uuid REFERENCES service_request_occurrences(id),
 policy_id bigint NOT NULL REFERENCES refund_policy_versions(id),
 customer_id uuid NOT NULL, requested bigint NOT NULL CHECK(requested>0),
 category varchar(40) NOT NULL, reason varchar(2000) NOT NULL,
 submitted_at timestamptz NOT NULL, deadline timestamptz NOT NULL, review_by timestamptz NOT NULL,
 status varchar(16) NOT NULL CHECK(status IN ('SUBMITTED','APPROVED','REJECTED','COMPLETED','CANCELLED')),
 approved bigint CHECK(approved>0 AND approved<=requested), decision_note varchar(2000),
 decided_at timestamptz, decided_by uuid, refund_id uuid UNIQUE REFERENCES service_refunds(id),
 inspector_share bigint NOT NULL DEFAULT 0 CHECK(inspector_share>=0),
 commission_share bigint NOT NULL DEFAULT 0 CHECK(commission_share>=0),
 transfer_reference varchar(255), transferred_at timestamptz, closed_at timestamptz,
 closed_by uuid, cancellation_reason varchar(2000), reminded_at timestamptz,
 CHECK (status NOT IN ('APPROVED','COMPLETED','CANCELLED') OR (approved IS NOT NULL AND inspector_share+commission_share<=approved)),
 CHECK (status <> 'COMPLETED' OR (transfer_reference IS NOT NULL AND transferred_at IS NOT NULL))
);
CREATE UNIQUE INDEX refund_active_scope ON refund_requests(request_id,coalesce(occurrence_id,request_id)) WHERE status IN ('SUBMITTED','APPROVED');
CREATE UNIQUE INDEX refund_review_transfer ON refund_requests(lower(transfer_reference)) WHERE transfer_reference IS NOT NULL;
CREATE INDEX refund_reviews_customer ON refund_requests(customer_id,submitted_at DESC);
CREATE INDEX refund_reviews_due ON refund_requests(review_by) WHERE status='SUBMITTED' AND reminded_at IS NULL;
CREATE TABLE refund_documents (
 review_id uuid NOT NULL REFERENCES refund_requests(id), kind varchar(10) NOT NULL CHECK(kind IN ('EVIDENCE','RECEIPT')),
 filename text NOT NULL, content_type text NOT NULL, content bytea NOT NULL,
 PRIMARY KEY(review_id,kind)
);
CREATE TABLE refund_allocations (
 review_id uuid PRIMARY KEY REFERENCES refund_requests(id),
 deposit_amount bigint NOT NULL CHECK(deposit_amount>=0),
 balance_amount bigint NOT NULL CHECK(balance_amount>=0),
 CHECK(deposit_amount+balance_amount>0)
);

ALTER TABLE refund_policy_versions ADD COLUMN include_deposit boolean NOT NULL DEFAULT true;
ALTER TABLE refund_requests ADD COLUMN internal_note varchar(2000);
ALTER TABLE refund_requests ADD COLUMN submission_key uuid UNIQUE;
CREATE TABLE deposit_refunds(
 id uuid PRIMARY KEY REFERENCES refund_requests(id), amount bigint NOT NULL CHECK(amount>0),
 status varchar(12) NOT NULL CHECK(status IN ('INITIATED','COMPLETED','CANCELLED'))
);
