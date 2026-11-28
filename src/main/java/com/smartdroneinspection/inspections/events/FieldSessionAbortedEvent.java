package com.smartdroneinspection.inspections.events;

import java.time.Instant;
import java.util.UUID;

/** Domain event emitted when an on-site field session is aborted by the inspector. */
public record FieldSessionAbortedEvent(
    UUID inspectionId,
    UUID ownerCustomerId,
    UUID sessionId,
    UUID inspectorId,
    String abortReason,
    Instant abortedAt,
    boolean windowExpired) {

  public FieldSessionAbortedEvent(
      UUID inspectionId,
      UUID ownerCustomerId,
      UUID sessionId,
      UUID inspectorId,
      String abortReason,
      Instant abortedAt) {
    this(inspectionId, ownerCustomerId, sessionId, inspectorId, abortReason, abortedAt, false);
  }
}
