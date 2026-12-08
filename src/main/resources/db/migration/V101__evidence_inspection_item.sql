ALTER TABLE evidence
  ADD COLUMN IF NOT EXISTS inspection_item VARCHAR(300);

ALTER TABLE evidence_upload_sessions
  ADD COLUMN IF NOT EXISTS inspection_item VARCHAR(300);

CREATE INDEX IF NOT EXISTS idx_evidence_inspection_item
  ON evidence (inspection_id, inspection_item)
  WHERE is_deleted = false;
