ALTER TABLE platform_operations_settings
    ADD COLUMN pre_flight_validity_hours integer NOT NULL DEFAULT 2;

ALTER TABLE platform_operations_settings
    ADD CONSTRAINT ck_platform_operations_settings_pre_flight_hours
        CHECK (pre_flight_validity_hours BETWEEN 0 AND 24);
