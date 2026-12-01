package com.smartdroneinspection.shared.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Shared boundary port allowing {@code inspections} dispatch recovery operations (reschedule,
 * reassign, cancel, acceptance timeout) to stay synchronized with linked MF2 contract occurrences
 * without creating a module dependency cycle.
 */
public interface InspectionContractSyncPort {

  record TimeoutRevertResult(UUID requestId, UUID assignedManagerId, int occurrenceIndex) {}

  record BusyOccurrenceSlot(
      UUID occurrenceId,
      UUID inspectionId,
      UUID inspectorId,
      UUID droneId,
      Instant startAt,
      Instant endAt,
      String assetName) {}

  record LinkedRequestInfo(UUID requestId, UUID assignedManagerId, String assetName) {
    public LinkedRequestInfo(UUID requestId, UUID assignedManagerId) {
      this(requestId, assignedManagerId, null);
    }
  }

  default Optional<LinkedRequestInfo> findLinkedRequestInfo(UUID inspectionId) {
    return Optional.empty();
  }

  default List<BusyOccurrenceSlot> findBusySlotsInRange(
      Instant from, Instant to, UUID excludeInspectionId) {
    return List.of();
  }

  boolean hasScheduleConflict(
      UUID inspectorId, UUID droneId, Instant start, Instant end, UUID excludeInspectionId);

  void syncRescheduleFromInspection(
      UUID inspectionId, Instant plannedStartAt, Instant plannedEndAt);

  void syncReassignFromInspection(UUID inspectionId, UUID newInspectorId, UUID newDroneId);

  void syncCancelFromInspection(UUID inspectionId, String reason);

  default Optional<TimeoutRevertResult> syncTimeoutRevertFromInspection(
      UUID inspectionId, UUID timedOutInspectorId, Instant timedOutAt) {
    return Optional.empty();
  }

  boolean isLinkedOccurrencePaidOrAccepted(UUID inspectionId);

  boolean hasActiveReinspectionRequest(UUID ownerCustomerId, UUID assetId, UUID sourceInspectionId);
}
