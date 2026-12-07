ALTER TABLE platform_operations_settings
    ADD COLUMN geofence_proximity_buffer_meters integer NOT NULL DEFAULT 50;

ALTER TABLE platform_operations_settings
    ADD CONSTRAINT ck_platform_operations_settings_geofence_buffer
        CHECK (geofence_proximity_buffer_meters BETWEEN 10 AND 5000);
