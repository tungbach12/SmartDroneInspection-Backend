ALTER TABLE inspector_applications
    ADD COLUMN IF NOT EXISTS citizen_id_front_file_key VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS citizen_id_back_file_key VARCHAR(1000);

ALTER TABLE inspector_profiles
    ADD COLUMN IF NOT EXISTS citizen_id_front_file_key VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS citizen_id_back_file_key VARCHAR(1000);
