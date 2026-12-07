-- V92: Live telemetry & imported flight log geofence proximity and breach logs

CREATE TABLE flight_airspace_violations (
    id UUID PRIMARY KEY,
    inspection_id UUID NOT NULL REFERENCES inspections(id) ON DELETE CASCADE,
    field_session_id UUID NOT NULL REFERENCES field_sessions(id) ON DELETE CASCADE,
    flight_id UUID REFERENCES field_session_flights(id) ON DELETE SET NULL,
    inspector_id UUID NOT NULL REFERENCES users(id),
    drone_id UUID REFERENCES drones(id),
    zone_code VARCHAR(64) NOT NULL,
    zone_name VARCHAR(255) NOT NULL,
    zone_type VARCHAR(24) NOT NULL,
    violation_severity VARCHAR(24) NOT NULL CHECK (violation_severity IN ('PROXIMITY_50M', 'NO_FLY_BREACH', 'RESTRICTED_ENTRY')),
    distance_to_zone_meters NUMERIC(8,2) NOT NULL,
    latitude NUMERIC(9,6) NOT NULL,
    longitude NUMERIC(9,6) NOT NULL,
    altitude_meters NUMERIC(8,2),
    detection_source VARCHAR(24) NOT NULL CHECK (detection_source IN ('LIVE_TELEMETRY', 'IMPORTED_LOG')),
    detected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    acknowledged_at TIMESTAMPTZ,
    acknowledged_by_user_id UUID
);

CREATE INDEX ix_flight_violations_session
    ON flight_airspace_violations (field_session_id, detected_at DESC);

CREATE INDEX ix_flight_violations_inspection
    ON flight_airspace_violations (inspection_id, detected_at DESC);
