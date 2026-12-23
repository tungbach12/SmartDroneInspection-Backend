package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record UpdatePlatformOperationsSettingsRequest(
    @NotNull @Min(1) @Max(720) Integer assignmentAcceptanceTimeoutHours,
    @Min(0) @Max(365) Integer serviceRequestLeadDays,
    @Min(10) @Max(600) Integer apiRequestTimeoutSeconds,
    @Min(10) @Max(5000) Integer geofenceProximityBufferMeters,
    @Min(0) @Max(24) Integer preFlightValidityHours,
    Boolean blockEarlyInspectionStart) {

  public UpdatePlatformOperationsSettingsRequest(
      Integer assignmentAcceptanceTimeoutHours,
      Integer serviceRequestLeadDays,
      Integer apiRequestTimeoutSeconds) {
    this(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        null,
        null,
        null);
  }

  public UpdatePlatformOperationsSettingsRequest(
      Integer assignmentAcceptanceTimeoutHours,
      Integer serviceRequestLeadDays,
      Integer apiRequestTimeoutSeconds,
      Integer geofenceProximityBufferMeters) {
    this(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        null,
        null);
  }

  public UpdatePlatformOperationsSettingsRequest(
      Integer assignmentAcceptanceTimeoutHours,
      Integer serviceRequestLeadDays,
      Integer apiRequestTimeoutSeconds,
      Integer geofenceProximityBufferMeters,
      Integer preFlightValidityHours) {
    this(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        preFlightValidityHours,
        null);
  }
}
