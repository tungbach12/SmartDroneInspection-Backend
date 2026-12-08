package com.smartdroneinspection.inspections.api.dto.response;

import com.smartdroneinspection.inspections.domain.enums.EvidenceProcessingStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record EvidenceResponse(
    UUID id,
    UUID inspectionId,
    UUID fieldSessionId,
    String fileName,
    String contentType,
    long sizeBytes,
    Long originalSizeBytes,
    String objectKey,
    Instant captureTime,
    BigDecimal latitude,
    BigDecimal longitude,
    String locationDescription,
    boolean isDeleted,
    Instant createdAt,
    EvidenceProcessingStatus processingStatus,
    String processingError,
    boolean hasThumbnail,
    Integer mediaWidth,
    Integer mediaHeight,
    Double durationSeconds,
    Instant processedAt,
    UUID sourceVideoEvidenceId,
    Double sourceTimestampSeconds,
    String inspectionItem) {

  public EvidenceResponse(
      UUID id,
      UUID inspectionId,
      UUID fieldSessionId,
      String fileName,
      String contentType,
      long sizeBytes,
      Long originalSizeBytes,
      String objectKey,
      Instant captureTime,
      BigDecimal latitude,
      BigDecimal longitude,
      String locationDescription,
      boolean isDeleted,
      Instant createdAt,
      EvidenceProcessingStatus processingStatus,
      String processingError,
      boolean hasThumbnail,
      Integer mediaWidth,
      Integer mediaHeight,
      Double durationSeconds,
      Instant processedAt,
      UUID sourceVideoEvidenceId,
      Double sourceTimestampSeconds) {
    this(
        id,
        inspectionId,
        fieldSessionId,
        fileName,
        contentType,
        sizeBytes,
        originalSizeBytes,
        objectKey,
        captureTime,
        latitude,
        longitude,
        locationDescription,
        isDeleted,
        createdAt,
        processingStatus,
        processingError,
        hasThumbnail,
        mediaWidth,
        mediaHeight,
        durationSeconds,
        processedAt,
        sourceVideoEvidenceId,
        sourceTimestampSeconds,
        null);
  }
}
