CREATE TABLE contract_template_versions (
    id uuid PRIMARY KEY,
    contract_type varchar(16) NOT NULL CHECK (contract_type IN ('ONE_TIME', 'RECURRING')),
    version_no integer NOT NULL CHECK (version_no > 0),
    title varchar(200) NOT NULL,
    notes varchar(1000),
    file_name varchar(255) NOT NULL,
    content_type varchar(150) NOT NULL,
    size_bytes bigint NOT NULL,
    object_key varchar(1000) NOT NULL,
    active boolean NOT NULL DEFAULT false,
    created_by_user_id uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (contract_type, version_no)
);

CREATE UNIQUE INDEX uq_contract_template_active_type
    ON contract_template_versions (contract_type) WHERE active;

CREATE TABLE service_request_contract_drafts (
    id uuid PRIMARY KEY,
    service_request_id uuid NOT NULL REFERENCES service_requests(id) ON DELETE CASCADE,
    template_version_id uuid NOT NULL REFERENCES contract_template_versions(id),
    draft_version_no integer NOT NULL CHECK (draft_version_no > 0),
    file_name varchar(255) NOT NULL,
    size_bytes bigint NOT NULL,
    object_key varchar(1000) NOT NULL,
    created_by_user_id uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (service_request_id, draft_version_no)
);

ALTER TABLE service_requests
    ADD COLUMN contract_template_version_id uuid REFERENCES contract_template_versions(id),
    ADD COLUMN contract_draft_version_id uuid REFERENCES service_request_contract_drafts(id),
    ADD COLUMN contract_draft_file_name varchar(255),
    ADD COLUMN contract_draft_object_key varchar(1000),
    ADD COLUMN contract_draft_updated_at timestamptz;
