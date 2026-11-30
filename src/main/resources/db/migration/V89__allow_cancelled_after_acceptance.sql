-- Preserve accepted quote snapshots when a contracted service request transitions to CANCELLED
-- after all contracted flight occurrences are cancelled.
ALTER TABLE service_requests
    DROP CONSTRAINT IF EXISTS ck_service_requests_acceptance_v33;

ALTER TABLE service_requests
    ADD CONSTRAINT ck_service_requests_acceptance_v33 CHECK (
        (
            status IN ('OPEN', 'QUOTED')
            AND accepted_quote_id IS NULL
            AND accepted_at IS NULL
            AND accepted_terms_snapshot IS NULL
        )
        OR (
            status IN ('ACCEPTED', 'CONTRACT_SIGNED', 'ASSIGNED')
            AND accepted_quote_id IS NOT NULL
            AND accepted_at IS NOT NULL
            AND accepted_terms_snapshot IS NOT NULL
        )
        OR (
            status = 'CANCELLED'
            AND (
                (accepted_quote_id IS NULL AND accepted_at IS NULL AND accepted_terms_snapshot IS NULL)
                OR (accepted_quote_id IS NOT NULL AND accepted_at IS NOT NULL AND accepted_terms_snapshot IS NOT NULL)
            )
        )
    );
