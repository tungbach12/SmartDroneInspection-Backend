package com.smartdroneinspection.inspections.api.dto.response;

import com.smartdroneinspection.inspections.domain.enums.FindingSeverity;
import com.smartdroneinspection.inspections.domain.enums.FindingStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A finding as the API returns it, including its current MF4 forwarding state. */
public record FindingResponse(
    UUID id,
    UUID inspectionId,
    UUID evidenceId,
    String findingCode,
    String defectLabel,
    FindingSeverity severity,
    String boundingBox,
    String technicalNotes,
    FindingStatus status,
    String modelName,
    BigDecimal confidence,
    boolean isDeleted,
    Instant createdAt,
    BigDecimal evidenceLatitude,
    BigDecimal evidenceLongitude,
    Instant evidenceCaptureTime,
    String evidenceFileName,
    String evidenceInspectionItem) {

  public FindingResponse(
      UUID id,
      UUID inspectionId,
      UUID evidenceId,
      String findingCode,
      String defectLabel,
      FindingSeverity severity,
      String boundingBox,
      String technicalNotes,
      FindingStatus status,
      String modelName,
      BigDecimal confidence,
      boolean isDeleted,
      Instant createdAt) {
    this(
        id,
        inspectionId,
        evidenceId,
        findingCode,
        defectLabel,
        severity,
        boundingBox,
        technicalNotes,
        status,
        modelName,
        confidence,
        isDeleted,
        createdAt,
        null,
        null,
        null,
        null,
        null);
  }
}
