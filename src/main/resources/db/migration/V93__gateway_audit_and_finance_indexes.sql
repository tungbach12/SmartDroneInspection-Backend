-- V93: Indexes for centralized flight-log monitoring and gateway transaction audit logs

CREATE INDEX IF NOT EXISTS ix_gateway_tx_status_received
    ON gateway_inbound_transactions (gateway, status, received_at DESC);

CREATE INDEX IF NOT EXISTS ix_gateway_tx_order_code
    ON gateway_inbound_transactions (order_code);

CREATE INDEX IF NOT EXISTS ix_field_session_flights_date
    ON field_session_flights (flight_date DESC, created_at DESC);
