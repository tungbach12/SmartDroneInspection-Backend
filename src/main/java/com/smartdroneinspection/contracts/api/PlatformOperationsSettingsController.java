package com.smartdroneinspection.contracts.api;

import com.smartdroneinspection.contracts.api.dto.request.UpdatePlatformOperationsSettingsRequest;
import com.smartdroneinspection.contracts.api.dto.response.PlatformOperationsSettingsResponse;
import com.smartdroneinspection.contracts.service.PlatformOperationsSettingsService;
import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/platform/operations-settings")
public class PlatformOperationsSettingsController {

  private final PlatformOperationsSettingsService operationsSettings;

  public PlatformOperationsSettingsController(
      PlatformOperationsSettingsService operationsSettings) {
    this.operationsSettings = operationsSettings;
  }

  public record ClientTimeoutResponse(
      int apiRequestTimeoutSeconds,
      int geofenceProximityBufferMeters,
      int preFlightValidityHours,
      boolean blockEarlyInspectionStart) {
    public ClientTimeoutResponse(int apiRequestTimeoutSeconds) {
      this(
          apiRequestTimeoutSeconds,
          PlatformOperationsPolicyPort.DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS,
          PlatformOperationsPolicyPort.DEFAULT_PRE_FLIGHT_VALIDITY_HOURS,
          PlatformOperationsPolicyPort.DEFAULT_BLOCK_EARLY_INSPECTION_START);
    }

    public ClientTimeoutResponse(int apiRequestTimeoutSeconds, int geofenceProximityBufferMeters) {
      this(
          apiRequestTimeoutSeconds,
          geofenceProximityBufferMeters,
          PlatformOperationsPolicyPort.DEFAULT_PRE_FLIGHT_VALIDITY_HOURS,
          PlatformOperationsPolicyPort.DEFAULT_BLOCK_EARLY_INSPECTION_START);
    }

    public ClientTimeoutResponse(
        int apiRequestTimeoutSeconds,
        int geofenceProximityBufferMeters,
        int preFlightValidityHours) {
      this(
          apiRequestTimeoutSeconds,
          geofenceProximityBufferMeters,
          preFlightValidityHours,
          PlatformOperationsPolicyPort.DEFAULT_BLOCK_EARLY_INSPECTION_START);
    }
  }

  @GetMapping("/client-timeout")
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<ClientTimeoutResponse> getClientTimeout() {
    return ApiResponse.success(
        new ClientTimeoutResponse(
            operationsSettings.getApiRequestTimeoutSeconds(),
            operationsSettings.getGeofenceProximityBufferMeters(),
            operationsSettings.getPreFlightValidityHours(),
            operationsSettings.isBlockEarlyInspectionStart()));
  }

  @GetMapping
  @PreAuthorize("hasRole('ADMIN')")
  public ApiResponse<PlatformOperationsSettingsResponse> getSettings(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(operationsSettings.getSettings(actorId(jwt)));
  }

  @PutMapping
  @PreAuthorize("hasRole('ADMIN')")
  public ApiResponse<PlatformOperationsSettingsResponse> updateSettings(
      @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody UpdatePlatformOperationsSettingsRequest request) {
    return ApiResponse.success(
        operationsSettings.updateSettings(
            actorId(jwt),
            request.assignmentAcceptanceTimeoutHours(),
            request.serviceRequestLeadDays(),
            request.apiRequestTimeoutSeconds(),
            request.geofenceProximityBufferMeters(),
            request.preFlightValidityHours(),
            request.blockEarlyInspectionStart()));
  }

  private static UUID actorId(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }
}
