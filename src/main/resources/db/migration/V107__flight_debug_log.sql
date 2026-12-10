ALTER TABLE field_session_flights
    ADD COLUMN IF NOT EXISTS debug_log_json text;
