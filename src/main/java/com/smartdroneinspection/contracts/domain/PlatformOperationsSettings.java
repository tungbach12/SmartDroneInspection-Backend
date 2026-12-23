package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Platform-wide operational policies configured by Admin (e.g., Step 4 timeout and lead days). */
@Entity
@Table(name = "platform_operations_settings")
public class PlatformOperationsSettings {

  public static final int MIN_TIMEOUT_HOURS = 1;
  public static final int MAX_TIMEOUT_HOURS = 720;
  public static final int MIN_SERVICE_REQUEST_LEAD_DAYS = 0;
  public static final int MAX_SERVICE_REQUEST_LEAD_DAYS = 365;
  public static final int MIN_API_TIMEOUT_SECONDS = 10;
  public static final int MAX_API_TIMEOUT_SECONDS = 600;
  public static final int MIN_GEOFENCE_PROXIMITY_BUFFER_METERS = 10;
  public static final int MAX_GEOFENCE_PROXIMITY_BUFFER_METERS = 5000;
  public static final int MIN_PRE_FLIGHT_VALIDITY_HOURS = 0;
  public static final int MAX_PRE_FLIGHT_VALIDITY_HOURS = 24;

  @Id @GeneratedValue private UUID id;

  @Column(name = "assignment_acceptance_timeout_hours", nullable = false)
  private int assignmentAcceptanceTimeoutHours =
      PlatformOperationsPolicyPort.DEFAULT_ASSIGNMENT_ACCEPTANCE_TIMEOUT_HOURS;

  @Column(name = "service_request_lead_days", nullable = false)
  private int serviceRequestLeadDays =
      PlatformOperationsPolicyPort.DEFAULT_SERVICE_REQUEST_LEAD_DAYS;

  @Column(name = "api_request_timeout_seconds", nullable = false)
  private int apiRequestTimeoutSeconds =
      PlatformOperationsPolicyPort.DEFAULT_API_REQUEST_TIMEOUT_SECONDS;

  @Column(name = "geofence_proximity_buffer_meters", nullable = false)
  private int geofenceProximityBufferMeters =
      PlatformOperationsPolicyPort.DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS;

  @Column(name = "pre_flight_validity_hours", nullable = false)
  private int preFlightValidityHours =
      PlatformOperationsPolicyPort.DEFAULT_PRE_FLIGHT_VALIDITY_HOURS;

  @Column(name = "block_early_inspection_start", nullable = false)
  private boolean blockEarlyInspectionStart =
      PlatformOperationsPolicyPort.DEFAULT_BLOCK_EARLY_INSPECTION_START;

  @Column(name = "updated_by_user_id")
  private UUID updatedByUserId;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  protected PlatformOperationsSettings() {}

  public PlatformOperationsSettings(int assignmentAcceptanceTimeoutHours, UUID updatedByUserId) {
    this(
        assignmentAcceptanceTimeoutHours,
        PlatformOperationsPolicyPort.DEFAULT_SERVICE_REQUEST_LEAD_DAYS,
        updatedByUserId);
  }

  public PlatformOperationsSettings(
      int assignmentAcceptanceTimeoutHours, int serviceRequestLeadDays, UUID updatedByUserId) {
    this(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        PlatformOperationsPolicyPort.DEFAULT_API_REQUEST_TIMEOUT_SECONDS,
        updatedByUserId);
  }

  public PlatformOperationsSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      UUID updatedByUserId) {
    this(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        PlatformOperationsPolicyPort.DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS,
        updatedByUserId);
  }

  public PlatformOperationsSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      int geofenceProximityBufferMeters,
      UUID updatedByUserId) {
    this(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        PlatformOperationsPolicyPort.DEFAULT_PRE_FLIGHT_VALIDITY_HOURS,
        updatedByUserId);
  }

  public PlatformOperationsSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      int geofenceProximityBufferMeters,
      int preFlightValidityHours,
      UUID updatedByUserId) {
    this(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        preFlightValidityHours,
        PlatformOperationsPolicyPort.DEFAULT_BLOCK_EARLY_INSPECTION_START,
        updatedByUserId);
  }

  public PlatformOperationsSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      int geofenceProximityBufferMeters,
      int preFlightValidityHours,
      boolean blockEarlyInspectionStart,
      UUID updatedByUserId) {
    updateSettings(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        preFlightValidityHours,
        blockEarlyInspectionStart,
        updatedByUserId);
  }

  public void updateTimeoutHours(int assignmentAcceptanceTimeoutHours, UUID updatedByUserId) {
    updateSettings(
        assignmentAcceptanceTimeoutHours,
        this.serviceRequestLeadDays,
        this.apiRequestTimeoutSeconds,
        updatedByUserId);
  }

  public void updateSettings(
      int assignmentAcceptanceTimeoutHours, int serviceRequestLeadDays, UUID updatedByUserId) {
    updateSettings(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        this.apiRequestTimeoutSeconds,
        updatedByUserId);
  }

  public void updateSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      UUID updatedByUserId) {
    updateSettings(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        this.geofenceProximityBufferMeters,
        updatedByUserId);
  }

  public void updateSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      int geofenceProximityBufferMeters,
      UUID updatedByUserId) {
    updateSettings(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        this.preFlightValidityHours,
        updatedByUserId);
  }

  public void updateSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      int geofenceProximityBufferMeters,
      int preFlightValidityHours,
      UUID updatedByUserId) {
    updateSettings(
        assignmentAcceptanceTimeoutHours,
        serviceRequestLeadDays,
        apiRequestTimeoutSeconds,
        geofenceProximityBufferMeters,
        preFlightValidityHours,
        this.blockEarlyInspectionStart,
        updatedByUserId);
  }

  public void updateSettings(
      int assignmentAcceptanceTimeoutHours,
      int serviceRequestLeadDays,
      int apiRequestTimeoutSeconds,
      int geofenceProximityBufferMeters,
      int preFlightValidityHours,
      boolean blockEarlyInspectionStart,
      UUID updatedByUserId) {
    if (assignmentAcceptanceTimeoutHours < MIN_TIMEOUT_HOURS
        || assignmentAcceptanceTimeoutHours > MAX_TIMEOUT_HOURS) {
      throw new IllegalArgumentException(
          "Assignment acceptance timeout must be between "
              + MIN_TIMEOUT_HOURS
              + " and "
              + MAX_TIMEOUT_HOURS
              + " hours");
    }
    if (serviceRequestLeadDays < MIN_SERVICE_REQUEST_LEAD_DAYS
        || serviceRequestLeadDays > MAX_SERVICE_REQUEST_LEAD_DAYS) {
      throw new IllegalArgumentException(
          "Service request minimum lead days must be between "
              + MIN_SERVICE_REQUEST_LEAD_DAYS
              + " and "
              + MAX_SERVICE_REQUEST_LEAD_DAYS
              + " days");
    }
    if (apiRequestTimeoutSeconds < MIN_API_TIMEOUT_SECONDS
        || apiRequestTimeoutSeconds > MAX_API_TIMEOUT_SECONDS) {
      throw new IllegalArgumentException(
          "API request timeout must be between "
              + MIN_API_TIMEOUT_SECONDS
              + " and "
              + MAX_API_TIMEOUT_SECONDS
              + " seconds");
    }
    if (geofenceProximityBufferMeters < MIN_GEOFENCE_PROXIMITY_BUFFER_METERS
        || geofenceProximityBufferMeters > MAX_GEOFENCE_PROXIMITY_BUFFER_METERS) {
      throw new IllegalArgumentException(
          "Geofence proximity warning radius must be between "
              + MIN_GEOFENCE_PROXIMITY_BUFFER_METERS
              + " and "
              + MAX_GEOFENCE_PROXIMITY_BUFFER_METERS
              + " meters");
    }
    if (preFlightValidityHours < MIN_PRE_FLIGHT_VALIDITY_HOURS
        || preFlightValidityHours > MAX_PRE_FLIGHT_VALIDITY_HOURS) {
      throw new IllegalArgumentException(
          "Pre-flight validity window must be between "
              + MIN_PRE_FLIGHT_VALIDITY_HOURS
              + " and "
              + MAX_PRE_FLIGHT_VALIDITY_HOURS
              + " hours");
    }
    this.assignmentAcceptanceTimeoutHours = assignmentAcceptanceTimeoutHours;
    this.serviceRequestLeadDays = serviceRequestLeadDays;
    this.apiRequestTimeoutSeconds = apiRequestTimeoutSeconds;
    this.geofenceProximityBufferMeters = geofenceProximityBufferMeters;
    this.preFlightValidityHours = preFlightValidityHours;
    this.blockEarlyInspectionStart = blockEarlyInspectionStart;
    this.updatedByUserId = updatedByUserId;
    this.updatedAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public int getAssignmentAcceptanceTimeoutHours() {
    return assignmentAcceptanceTimeoutHours;
  }

  public int getServiceRequestLeadDays() {
    return serviceRequestLeadDays;
  }

  public int getApiRequestTimeoutSeconds() {
    return apiRequestTimeoutSeconds;
  }

  public int getGeofenceProximityBufferMeters() {
    return geofenceProximityBufferMeters;
  }

  public int getPreFlightValidityHours() {
    return preFlightValidityHours;
  }

  public boolean isBlockEarlyInspectionStart() {
    return blockEarlyInspectionStart;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
