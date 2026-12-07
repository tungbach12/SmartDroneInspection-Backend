package com.smartdroneinspection.inspections.api.dto.response;

import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SmartDroneHubTelemetryResponse(
    UUID inspectionId,
    UUID fieldSessionId,
    String missionState,
    String telemetrySource,
    boolean connected,
    String signalState,
    Instant lastUpdateAt,
    BigDecimal latitude,
    BigDecimal longitude,
    Double altitudeMeters,
    Double groundSpeedMps,
    Double headingDeg,
    Integer batteryPercent,
    Integer gpsFixType,
    Integer satellitesVisible,
    String flightMode,
    Boolean armed,
    Integer currentWaypoint,
    double distanceFlownMeters,
    List<SmartDroneHubPort.FlightTracePoint> flightTrace,
    AirspaceZoneAdvisor.AirspaceProximityAssessment airspaceProximity,
    Integer geofenceProximityBufferMeters) {

  public SmartDroneHubTelemetryResponse {
    flightTrace = flightTrace == null ? List.of() : List.copyOf(flightTrace);
  }

  public SmartDroneHubTelemetryResponse(
      UUID inspectionId,
      UUID fieldSessionId,
      String missionState,
      String telemetrySource,
      boolean connected,
      String signalState,
      Instant lastUpdateAt,
      BigDecimal latitude,
      BigDecimal longitude,
      Double altitudeMeters,
      Double groundSpeedMps,
      Double headingDeg,
      Integer batteryPercent,
      Integer gpsFixType,
      Integer satellitesVisible,
      String flightMode,
      Boolean armed,
      Integer currentWaypoint,
      double distanceFlownMeters) {
    this(
        inspectionId,
        fieldSessionId,
        missionState,
        telemetrySource,
        connected,
        signalState,
        lastUpdateAt,
        latitude,
        longitude,
        altitudeMeters,
        groundSpeedMps,
        headingDeg,
        batteryPercent,
        gpsFixType,
        satellitesVisible,
        flightMode,
        armed,
        currentWaypoint,
        distanceFlownMeters,
        List.of(),
        null,
        null);
  }

  public SmartDroneHubTelemetryResponse(
      UUID inspectionId,
      UUID fieldSessionId,
      String missionState,
      String telemetrySource,
      boolean connected,
      Instant lastUpdateAt,
      BigDecimal latitude,
      BigDecimal longitude,
      Double altitudeMeters,
      Double groundSpeedMps,
      Double headingDeg,
      Integer batteryPercent,
      String flightMode,
      Boolean armed,
      Integer currentWaypoint,
      double distanceFlownMeters) {
    this(
        inspectionId,
        fieldSessionId,
        missionState,
        telemetrySource,
        connected,
        connected ? "CONNECTED" : "DISCONNECTED",
        lastUpdateAt,
        latitude,
        longitude,
        altitudeMeters,
        groundSpeedMps,
        headingDeg,
        batteryPercent,
        null,
        null,
        flightMode,
        armed,
        currentWaypoint,
        distanceFlownMeters,
        List.of(),
        null,
        null);
  }
}
