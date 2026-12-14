ALTER TABLE contract_template_versions
    ADD COLUMN deleted_at timestamptz,
    ADD COLUMN deleted_by_user_id uuid REFERENCES users(id);

ALTER TABLE contract_template_versions
    ADD CONSTRAINT chk_contract_template_deleted_not_active
    CHECK (NOT active OR deleted_at IS NULL);

CREATE INDEX idx_contract_template_versions_type_deleted
    ON contract_template_versions (contract_type, version_no DESC)
    WHERE deleted_at IS NULL;
