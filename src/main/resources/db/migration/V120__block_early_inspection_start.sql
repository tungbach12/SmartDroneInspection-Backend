ALTER TABLE platform_operations_settings
    ADD COLUMN IF NOT EXISTS block_early_inspection_start boolean NOT NULL DEFAULT false;
