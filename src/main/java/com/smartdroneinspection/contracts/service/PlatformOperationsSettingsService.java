package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.api.dto.response.PlatformOperationsSettingsResponse;
import com.smartdroneinspection.contracts.domain.PlatformOperationsSettings;
import com.smartdroneinspection.contracts.repository.PlatformOperationsSettingsRepository;
import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing Admin-configurable operational policies (dispatch timeout and scheduling lead
 * days).
 */
@Service
public class PlatformOperationsSettingsService implements PlatformOperationsPolicyPort {

  private final PlatformOperationsSettingsRepository repository;
  private final UserAccess users;

  public PlatformOperationsSettingsService(
      PlatformOperationsSettingsRepository repository, UserAccess users) {
    this.repository = repository;
    this.users = users;
  }

  @Override
  @Transactional(readOnly = true)
  public int getAssignmentAcceptanceTimeoutHours() {
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformOperationsSettings::getAssignmentAcceptanceTimeoutHours)
        .orElse(DEFAULT_ASSIGNMENT_ACCEPTANCE_TIMEOUT_HOURS);
  }

  @Override
  @Transactional(readOnly = true)
  public int getServiceRequestLeadDays() {
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformOperationsSettings::getServiceRequestLeadDays)
        .orElse(DEFAULT_SERVICE_REQUEST_LEAD_DAYS);
  }

  @Override
  @Transactional(readOnly = true)
  public int getApiRequestTimeoutSeconds() {
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformOperationsSettings::getApiRequestTimeoutSeconds)
        .orElse(DEFAULT_API_REQUEST_TIMEOUT_SECONDS);
  }

  @Override
  @Transactional(readOnly = true)
  public int getGeofenceProximityBufferMeters() {
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformOperationsSettings::getGeofenceProximityBufferMeters)
        .orElse(DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS);
  }

  @Override
  @Transactional(readOnly = true)
  public int getPreFlightValidityHours() {
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformOperationsSettings::getPreFlightValidityHours)
        .orElse(DEFAULT_PRE_FLIGHT_VALIDITY_HOURS);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean isBlockEarlyInspectionStart() {
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformOperationsSettings::isBlockEarlyInspectionStart)
        .orElse(DEFAULT_BLOCK_EARLY_INSPECTION_START);
  }

  @Transactional(readOnly = true)
  public PlatformOperationsSettingsResponse getSettings(UUID actorId) {
    requireAdmin(actorId);
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformOperationsSettingsResponse::from)
        .orElseGet(PlatformOperationsSettingsResponse::defaults);
  }

  @Transactional
  public PlatformOperationsSettingsResponse updateSettings(
      UUID actorId, int assignmentAcceptanceTimeoutHours) {
    return updateSettings(actorId, assignmentAcceptanceTimeoutHours, null, null);
  }

  @Transactional
  public PlatformOperationsSettingsResponse updateSettings(
      UUID actorId, int assignmentAcceptanceTimeoutHours, Integer serviceRequestLeadDays) {
    return updateSettings(actorId, assignmentAcceptanceTimeoutHours, serviceRequestLeadDays, null);
  }

  @Transactional
  public PlatformOperationsSettingsResponse updateSettings(
      UUID actorId,
      int assignmentAcceptanceTimeoutHours,
      Integer serviceRequestLeadDays,
      Integer apiRequestTimeoutSeconds) {
    return updateSettings(
        actorId,
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        null);
  }

  @Transactional
  public PlatformOperationsSettingsResponse updateSettings(
      UUID actorId,
      int assignmentAcceptanceTimeoutHours,
      Integer serviceRequestLeadDays,
      Integer apiRequestTimeoutSeconds,
      Integer geofenceProximityBufferMeters) {
    return updateSettings(
        actorId,
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        null);
  }

  @Transactional
  public PlatformOperationsSettingsResponse updateSettings(
      UUID actorId,
      int assignmentAcceptanceTimeoutHours,
      Integer serviceRequestLeadDays,
      Integer apiRequestTimeoutSeconds,
      Integer geofenceProximityBufferMeters,
      Integer preFlightValidityHours) {
    return updateSettings(
        actorId,
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        preFlightValidityHours,
        null);
  }

  @Transactional
  public PlatformOperationsSettingsResponse updateSettings(
      UUID actorId,
      int assignmentAcceptanceTimeoutHours,
      Integer serviceRequestLeadDays,
      Integer apiRequestTimeoutSeconds,
      Integer geofenceProximityBufferMeters,
      Integer preFlightValidityHours,
      Boolean blockEarlyInspectionStart) {
    requireAdmin(actorId);
    PlatformOperationsSettings settings = repository.findFirstByOrderByUpdatedAtDesc().orElse(null);
    int resolvedLeadDays =
        serviceRequestLeadDays != null
            ? serviceRequestLeadDays
            : settings != null
                ? settings.getServiceRequestLeadDays()
                : DEFAULT_SERVICE_REQUEST_LEAD_DAYS;
    int resolvedTimeoutSeconds =
        apiRequestTimeoutSeconds != null
            ? apiRequestTimeoutSeconds
            : settings != null
                ? settings.getApiRequestTimeoutSeconds()
                : DEFAULT_API_REQUEST_TIMEOUT_SECONDS;
    int resolvedBufferMeters =
        geofenceProximityBufferMeters != null
            ? geofenceProximityBufferMeters
            : settings != null
                ? settings.getGeofenceProximityBufferMeters()
                : DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS;
    int resolvedPreFlightHours =
        preFlightValidityHours != null
            ? preFlightValidityHours
            : settings != null
                ? settings.getPreFlightValidityHours()
                : DEFAULT_PRE_FLIGHT_VALIDITY_HOURS;
    boolean resolvedBlockEarlyStart =
        blockEarlyInspectionStart != null
            ? blockEarlyInspectionStart
            : settings != null
                ? settings.isBlockEarlyInspectionStart()
                : DEFAULT_BLOCK_EARLY_INSPECTION_START;
    if (settings == null) {
      settings =
          new PlatformOperationsSettings(
              assignmentAcceptanceTimeoutHours,
              resolvedLeadDays,
              resolvedTimeoutSeconds,
              resolvedBufferMeters,
              resolvedPreFlightHours,
              resolvedBlockEarlyStart,
              actorId);
    } else {
      settings.updateSettings(
          assignmentAcceptanceTimeoutHours,
          resolvedLeadDays,
          resolvedTimeoutSeconds,
          resolvedBufferMeters,
          resolvedPreFlightHours,
          resolvedBlockEarlyStart,
          actorId);
    }
    return PlatformOperationsSettingsResponse.from(repository.saveAndFlush(settings));
  }

  private void requireAdmin(UUID actorId) {
    UserAccess.ActiveUser actor =
        users
            .findActiveUser(actorId)
            .orElseThrow(
                () -> new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User not active"));
    if (!actor.hasRole(Roles.ADMIN)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Admin can manage platform operations settings");
    }
  }
}
