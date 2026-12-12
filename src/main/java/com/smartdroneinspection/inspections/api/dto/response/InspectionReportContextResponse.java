package com.smartdroneinspection.inspections.api.dto.response;

import com.smartdroneinspection.inspections.api.dto.FieldSessionChecklistDto.ChecklistItemSnapshot;
import com.smartdroneinspection.inspections.api.dto.FieldSessionChecklistDto.PreFlightConditions;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Source facts attached to the current report version for authoring and reviewer display. */
public record InspectionReportContextResponse(
    String organizationName,
    String assetCode,
    String assetName,
    String assetLocation,
    String assetCategory,
    DroneContext assignedDrone,
    List<FieldSessionContext> fieldSessions,
    String reviewerQualificationDisclosure,
    Instant findingsConfirmedAt,
    List<FieldSessionFlightResponse> flights,
    List<String> inspectionItems,
    List<ItemEvidenceProgress> itemEvidenceProgress) {

  @com.fasterxml.jackson.annotation.JsonProperty("allRequirementsMet")
  public boolean allRequirementsMet() {
    return itemEvidenceProgress.stream().allMatch(ItemEvidenceProgress::met);
  }

  public InspectionReportContextResponse(
      String organizationName,
      String assetCode,
      String assetName,
      String assetLocation,
      String assetCategory,
      DroneContext assignedDrone,
      List<FieldSessionContext> fieldSessions,
      String reviewerQualificationDisclosure,
      Instant findingsConfirmedAt,
      List<FieldSessionFlightResponse> flights,
      List<String> inspectionItems) {
    this(
        organizationName,
        assetCode,
        assetName,
        assetLocation,
        assetCategory,
        assignedDrone,
        fieldSessions,
        reviewerQualificationDisclosure,
        findingsConfirmedAt,
        flights,
        inspectionItems,
        List.of());
  }

  public InspectionReportContextResponse {
    itemEvidenceProgress =
        itemEvidenceProgress == null ? List.of() : List.copyOf(itemEvidenceProgress);
    fieldSessions = fieldSessions == null ? List.of() : List.copyOf(fieldSessions);
    flights = flights == null ? List.of() : List.copyOf(flights);
    inspectionItems = inspectionItems == null ? List.of() : List.copyOf(inspectionItems);
  }

  public InspectionReportContextResponse(
      String organizationName,
      String assetCode,
      String assetName,
      String assetLocation,
      String assetCategory,
      DroneContext assignedDrone,
      List<FieldSessionContext> fieldSessions,
      String reviewerQualificationDisclosure,
      Instant findingsConfirmedAt,
      List<FieldSessionFlightResponse> flights) {
    this(
        organizationName,
        assetCode,
        assetName,
        assetLocation,
        assetCategory,
        assignedDrone,
        fieldSessions,
        reviewerQualificationDisclosure,
        findingsConfirmedAt,
        flights,
        List.of());
  }

  public InspectionReportContextResponse(
      String organizationName,
      String assetCode,
      String assetName,
      String assetLocation,
      String assetCategory,
      DroneContext assignedDrone,
      List<FieldSessionContext> fieldSessions,
      String reviewerQualificationDisclosure,
      Instant findingsConfirmedAt) {
    this(
        organizationName,
        assetCode,
        assetName,
        assetLocation,
        assetCategory,
        assignedDrone,
        fieldSessions,
        reviewerQualificationDisclosure,
        findingsConfirmedAt,
        List.of(),
        List.of());
  }

  public record DroneContext(String serialNumber, String manufacturer, String model) {}

  public record FieldSessionContext(
      UUID id,
      String status,
      Instant startedAt,
      Instant endedAt,
      String preFlightChecklistNote,
      String postponementReason,
      String abortReason,
      String outcomeNotes,
      String droneSerialNumber,
      String droneManufacturer,
      String droneModel,
      LocalDate sessionDate,
      List<ChecklistItemSnapshot> preFlightChecklistSnapshot,
      PreFlightConditions preFlightConditions,
      List<ChecklistItemSnapshot> postFlightChecklistSnapshot) {

    public FieldSessionContext {
      preFlightChecklistSnapshot =
          preFlightChecklistSnapshot == null ? List.of() : List.copyOf(preFlightChecklistSnapshot);
      postFlightChecklistSnapshot =
          postFlightChecklistSnapshot == null
              ? List.of()
              : List.copyOf(postFlightChecklistSnapshot);
    }

    public FieldSessionContext(
        UUID id,
        String status,
        Instant startedAt,
        Instant endedAt,
        String preFlightChecklistNote,
        String postponementReason,
        String abortReason,
        String outcomeNotes,
        String droneSerialNumber,
        String droneManufacturer,
        String droneModel) {
      this(
          id,
          status,
          startedAt,
          endedAt,
          preFlightChecklistNote,
          postponementReason,
          abortReason,
          outcomeNotes,
          droneSerialNumber,
          droneManufacturer,
          droneModel,
          null,
          List.of(),
          null,
          List.of());
    }
  }
}
