package com.smartdroneinspection.shared.api;

/** Read boundary exposing Admin-configured operational dispatch policies across modules. */
public interface PlatformOperationsPolicyPort {

  int DEFAULT_ASSIGNMENT_ACCEPTANCE_TIMEOUT_HOURS = 24;
  int DEFAULT_SERVICE_REQUEST_LEAD_DAYS = 20;
  int DEFAULT_API_REQUEST_TIMEOUT_SECONDS = 120;
  int DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS = 50;
  int DEFAULT_PRE_FLIGHT_VALIDITY_HOURS = 2;
  boolean DEFAULT_BLOCK_EARLY_INSPECTION_START = false;

  int getAssignmentAcceptanceTimeoutHours();

  int getServiceRequestLeadDays();

  int getApiRequestTimeoutSeconds();

  default int getGeofenceProximityBufferMeters() {
    return DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS;
  }

  default int getPreFlightValidityHours() {
    return DEFAULT_PRE_FLIGHT_VALIDITY_HOURS;
  }

  default boolean isBlockEarlyInspectionStart() {
    return DEFAULT_BLOCK_EARLY_INSPECTION_START;
  }
}
