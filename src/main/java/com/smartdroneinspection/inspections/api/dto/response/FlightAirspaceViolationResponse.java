package com.smartdroneinspection.inspections.api.dto.response;

import com.smartdroneinspection.inspections.domain.FlightAirspaceViolation;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record FlightAirspaceViolationResponse(
    UUID id,
    UUID inspectionId,
    UUID fieldSessionId,
    UUID flightId,
    UUID inspectorId,
    UUID droneId,
    String zoneCode,
    String zoneName,
    String zoneType,
    String violationSeverity,
    BigDecimal distanceToZoneMeters,
    BigDecimal latitude,
    BigDecimal longitude,
    BigDecimal altitudeMeters,
    String detectionSource,
    Instant detectedAt,
    Instant acknowledgedAt,
    UUID acknowledgedByUserId) {

  public static FlightAirspaceViolationResponse from(FlightAirspaceViolation entity) {
    return new FlightAirspaceViolationResponse(
        entity.getId(),
        entity.getInspectionId(),
        entity.getFieldSessionId(),
        entity.getFlightId(),
        entity.getInspectorId(),
        entity.getDroneId(),
        entity.getZoneCode(),
        entity.getZoneName(),
        entity.getZoneType(),
        entity.getViolationSeverity(),
        entity.getDistanceToZoneMeters(),
        entity.getLatitude(),
        entity.getLongitude(),
        entity.getAltitudeMeters(),
        entity.getDetectionSource(),
        entity.getDetectedAt(),
        entity.getAcknowledgedAt(),
        entity.getAcknowledgedByUserId());
  }
}
