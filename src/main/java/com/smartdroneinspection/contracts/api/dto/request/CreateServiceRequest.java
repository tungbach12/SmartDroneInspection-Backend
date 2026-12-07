package com.smartdroneinspection.contracts.api.dto.request;

import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record CreateServiceRequest(
    UUID assetId,
    @Size(max = 4000) String description,
    @NotNull LocalDate requestedFrom,
    LocalDate requestedUntil,
    @NotBlank @Size(max = 64) String timezone,
    LocalTime windowStart,
    LocalTime windowEnd,
    @NotNull RequestType requestType,
    String recurrenceUnit,
    Integer recurrenceInterval,
    Integer occurrenceCount,
    LocalDate recurrenceEndDate,
    UUID sourceInspectionId,
    @Size(max = 20) List<@NotNull UUID> assetIds) {

  public CreateServiceRequest {
    assetIds =
        assetIds == null
            ? List.of()
            : Collections.unmodifiableList(
                new ArrayList<>(assetIds.stream().filter(Objects::nonNull).distinct().toList()));
  }

  public CreateServiceRequest(
      UUID assetId,
      String description,
      LocalDate requestedFrom,
      LocalDate requestedUntil,
      String timezone,
      LocalTime windowStart,
      LocalTime windowEnd,
      RequestType requestType,
      String recurrenceUnit,
      Integer recurrenceInterval,
      Integer occurrenceCount,
      LocalDate recurrenceEndDate,
      UUID sourceInspectionId) {
    this(
        assetId,
        description,
        requestedFrom,
        requestedUntil,
        timezone,
        windowStart,
        windowEnd,
        requestType,
        recurrenceUnit,
        recurrenceInterval,
        occurrenceCount,
        recurrenceEndDate,
        sourceInspectionId,
        assetId == null ? List.of() : List.of(assetId));
  }

  public CreateServiceRequest(
      UUID assetId,
      String description,
      LocalDate requestedFrom,
      LocalDate requestedUntil,
      String timezone,
      LocalTime windowStart,
      LocalTime windowEnd,
      RequestType requestType,
      String recurrenceUnit,
      Integer recurrenceInterval,
      Integer occurrenceCount,
      LocalDate recurrenceEndDate) {
    this(
        assetId,
        description,
        requestedFrom,
        requestedUntil,
        timezone,
        windowStart,
        windowEnd,
        requestType,
        recurrenceUnit,
        recurrenceInterval,
        occurrenceCount,
        recurrenceEndDate,
        null);
  }

  @AssertTrue(message = "At least one asset must be provided")
  public boolean hasAnyAsset() {
    return assetId != null || !assetIds.isEmpty();
  }

  public List<UUID> resolvedAssetIds() {
    if (!assetIds.isEmpty()) {
      return assetIds;
    }
    return assetId != null ? List.of(assetId) : List.of();
  }
}
