package com.smartdroneinspection.inspections.events;

import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted when a live drone telemetry frame is processed for an active inspection
 * flight slot, allowing real-time WebSocket streaming of drone coordinates and 50 m geofence status
 * to subscribed browsers.
 */
public record TelemetryUpdatedEvent(
    UUID inspectionId,
    UUID fieldSessionId,
    UUID flightId,
    String missionState,
    String telemetrySource,
    boolean connected,
    String signalState,
    Instant lastUpdateAt,
    BigDecimal latitude,
    BigDecimal longitude,
    Double altitudeMeters,
    Double groundSpeedMps,
    Double headingDeg,
    Integer batteryPercent,
    Integer gpsFixType,
    Integer satellitesVisible,
    String flightMode,
    Boolean armed,
    Integer currentWaypoint,
    double distanceFlownMeters,
    AirspaceZoneAdvisor.AirspaceProximityAssessment airspaceProximity,
    Integer geofenceProximityBufferMeters) {}
