package com.smartdroneinspection.inspections.api.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record InspectionScheduleAvailabilityResponse(
    UUID inspectionId,
    UUID currentInspectorId,
    String currentInspectorName,
    UUID currentDroneId,
    String currentDroneLabel,
    Instant rangeFrom,
    Instant rangeTo,
    List<InspectorAvailability> inspectors,
    List<BusySlot> currentDroneBusySlots) {

  public record InspectorAvailability(
      UUID inspectorId,
      String fullName,
      String avatarUrl,
      boolean current,
      Instant pilotLicenseExpiresAt,
      List<BusySlot> busySlots) {}

  public record BusySlot(
      UUID inspectionId,
      UUID inspectorId,
      UUID droneId,
      Instant startAt,
      Instant endAt,
      String assetName,
      String status,
      String source) {}
}
