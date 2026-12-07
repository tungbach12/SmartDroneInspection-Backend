package com.smartdroneinspection.inspections.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "flight_airspace_violations")
public class FlightAirspaceViolation {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "inspection_id", nullable = false, updatable = false)
  private UUID inspectionId;

  @Column(name = "field_session_id", nullable = false, updatable = false)
  private UUID fieldSessionId;

  @Column(name = "flight_id", updatable = false)
  private UUID flightId;

  @Column(name = "inspector_id", nullable = false, updatable = false)
  private UUID inspectorId;

  @Column(name = "drone_id", updatable = false)
  private UUID droneId;

  @Column(name = "zone_code", nullable = false, length = 64)
  private String zoneCode;

  @Column(name = "zone_name", nullable = false, length = 255)
  private String zoneName;

  @Column(name = "zone_type", nullable = false, length = 24)
  private String zoneType;

  @Column(name = "violation_severity", nullable = false, length = 24)
  private String violationSeverity;

  @Column(name = "distance_to_zone_meters", nullable = false, precision = 8, scale = 2)
  private BigDecimal distanceToZoneMeters;

  @Column(name = "latitude", nullable = false, precision = 9, scale = 6)
  private BigDecimal latitude;

  @Column(name = "longitude", nullable = false, precision = 9, scale = 6)
  private BigDecimal longitude;

  @Column(name = "altitude_meters", precision = 8, scale = 2)
  private BigDecimal altitudeMeters;

  @Column(name = "detection_source", nullable = false, length = 24)
  private String detectionSource;

  @Column(name = "detected_at", nullable = false, updatable = false)
  private Instant detectedAt;

  @Column(name = "acknowledged_at")
  private Instant acknowledgedAt;

  @Column(name = "acknowledged_by_user_id")
  private UUID acknowledgedByUserId;

  protected FlightAirspaceViolation() {}

  public FlightAirspaceViolation(
      UUID inspectionId,
      UUID fieldSessionId,
      UUID flightId,
      UUID inspectorId,
      UUID droneId,
      String zoneCode,
      String zoneName,
      String zoneType,
      String violationSeverity,
      BigDecimal distanceToZoneMeters,
      BigDecimal latitude,
      BigDecimal longitude,
      BigDecimal altitudeMeters,
      String detectionSource,
      Instant detectedAt) {
    this.id = UUID.randomUUID();
    this.inspectionId = inspectionId;
    this.fieldSessionId = fieldSessionId;
    this.flightId = flightId;
    this.inspectorId = inspectorId;
    this.droneId = droneId;
    this.zoneCode = zoneCode;
    this.zoneName = zoneName;
    this.zoneType = zoneType;
    this.violationSeverity = violationSeverity;
    this.distanceToZoneMeters = distanceToZoneMeters;
    this.latitude = latitude;
    this.longitude = longitude;
    this.altitudeMeters = altitudeMeters;
    this.detectionSource = detectionSource;
    this.detectedAt = detectedAt != null ? detectedAt : Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public UUID getInspectionId() {
    return inspectionId;
  }

  public UUID getFieldSessionId() {
    return fieldSessionId;
  }

  public UUID getFlightId() {
    return flightId;
  }

  public UUID getInspectorId() {
    return inspectorId;
  }

  public UUID getDroneId() {
    return droneId;
  }

  public String getZoneCode() {
    return zoneCode;
  }

  public String getZoneName() {
    return zoneName;
  }

  public String getZoneType() {
    return zoneType;
  }

  public String getViolationSeverity() {
    return violationSeverity;
  }

  public BigDecimal getDistanceToZoneMeters() {
    return distanceToZoneMeters;
  }

  public BigDecimal getLatitude() {
    return latitude;
  }

  public BigDecimal getLongitude() {
    return longitude;
  }

  public BigDecimal getAltitudeMeters() {
    return altitudeMeters;
  }

  public String getDetectionSource() {
    return detectionSource;
  }

  public Instant getDetectedAt() {
    return detectedAt;
  }

  public Instant getAcknowledgedAt() {
    return acknowledgedAt;
  }

  public UUID getAcknowledgedByUserId() {
    return acknowledgedByUserId;
  }

  public void acknowledge(UUID userId) {
    this.acknowledgedAt = Instant.now();
    this.acknowledgedByUserId = userId;
  }
}
