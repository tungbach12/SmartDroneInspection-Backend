package com.smartdroneinspection.inspections.api.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Centralized flight sortie audit row returned to Administrators. */
public record AdminFlightLogResponse(
    UUID flightId,
    UUID fieldSessionId,
    UUID inspectionId,
    UUID inspectorId,
    String inspectorName,
    String inspectorEmail,
    UUID droneId,
    String droneSerialNumber,
    String droneModel,
    UUID assetId,
    String assetName,
    int flightNumber,
    LocalDate flightDate,
    String flightLabel,
    String telemetrySource,
    Instant startedAt,
    Instant endedAt,
    Integer flightDurationSeconds,
    BigDecimal distanceFlownMeters,
    BigDecimal maxAltitudeMeters,
    Integer startBatteryPercent,
    Integer endBatteryPercent,
    String flightFinalState,
    boolean hasFlightReport,
    long airspaceViolationsCount,
    Instant createdAt) {}
