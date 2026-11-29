package com.smartdroneinspection.inspections.events;

import java.time.Instant;
import java.util.UUID;

/** Domain event emitted when an inspection is assigned or reassigned to an inspector. */
public record InspectionAssignedEvent(
    UUID inspectionId,
    UUID ownerCustomerId,
    UUID inspectorId,
    Instant plannedStartAt,
    boolean reassignment,
    boolean droneOnlyChange) {
  public InspectionAssignedEvent(
      UUID inspectionId, UUID ownerCustomerId, UUID inspectorId, Instant plannedStartAt) {
    this(inspectionId, ownerCustomerId, inspectorId, plannedStartAt, false, false);
  }

  public InspectionAssignedEvent(
      UUID inspectionId,
      UUID ownerCustomerId,
      UUID inspectorId,
      Instant plannedStartAt,
      boolean reassignment) {
    this(inspectionId, ownerCustomerId, inspectorId, plannedStartAt, reassignment, false);
  }
}
