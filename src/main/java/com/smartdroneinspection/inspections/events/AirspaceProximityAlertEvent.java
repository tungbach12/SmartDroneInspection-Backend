package com.smartdroneinspection.inspections.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted when drone telemetry or imported flight logs enter or approach within 50 m
 * of a prohibited or restricted airspace zone boundary.
 */
public record AirspaceProximityAlertEvent(
    UUID violationId,
    UUID inspectionId,
    UUID fieldSessionId,
    UUID ownerCustomerId,
    UUID inspectorId,
    UUID droneId,
    String zoneCode,
    String zoneName,
    String zoneType,
    String violationSeverity,
    BigDecimal distanceToZoneMeters,
    BigDecimal latitude,
    BigDecimal longitude,
    Double altitudeMeters,
    String detectionSource,
    Instant detectedAt) {}
