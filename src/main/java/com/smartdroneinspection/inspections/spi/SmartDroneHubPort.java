package com.smartdroneinspection.inspections.spi;

import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Inspection-owned outbound contract for read-only drone telemetry and demo mission metadata. */
public interface SmartDroneHubPort {

  Mission createMission(MissionRequest request);

  Telemetry missionTelemetry(UUID inspectionId, UUID fieldSessionId);

  FlightReport flightReport(UUID inspectionId, UUID fieldSessionId, Instant endedAt);

  default CapturedMedia missionRecording(UUID inspectionId, UUID fieldSessionId) {
    throw new UnsupportedOperationException("Mission recording is not supported by this adapter");
  }

  default CapturedMedia captureSnapshot(UUID inspectionId, UUID fieldSessionId) {
    throw new UnsupportedOperationException("Snapshot capture is not supported by this adapter");
  }

  default BridgeTicket issueBridgeTicket(UUID actorId, UUID inspectionId, UUID fieldSessionId) {
    throw new UnsupportedOperationException(
        "Remote bridge tickets are not supported by this adapter");
  }

  default void clearMission(UUID inspectionId, UUID fieldSessionId) {}

  record BridgeTicket(String ticket, int expiresInSeconds, String wsPath) {}

  record CapturedMedia(
      String fileName,
      String contentType,
      byte[] content,
      Instant capturedAt,
      BigDecimal latitude,
      BigDecimal longitude,
      String locationDescription) {}

  record MissionRequest(
      UUID inspectionId,
      UUID fieldSessionId,
      String assetName,
      BigDecimal latitude,
      BigDecimal longitude,
      List<String> inspectionItems,
      String telemetrySource) {}

  record Mission(
      UUID inspectionId,
      UUID fieldSessionId,
      String missionState,
      String telemetrySource,
      boolean connected,
      java.time.Instant lastUpdateAt,
      BigDecimal latitude,
      BigDecimal longitude,
      Double altitudeMeters,
      Double groundSpeedMps,
      Double headingDeg,
      Integer batteryPercent,
      String flightMode,
      Boolean armed,
      Integer currentWaypoint,
      double distanceFlownMeters) {}

  record Telemetry(
      UUID inspectionId,
      UUID fieldSessionId,
      String missionState,
      String telemetrySource,
      boolean connected,
      String signalState,
      java.time.Instant lastUpdateAt,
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
      List<FlightTracePoint> flightTrace,
      AirspaceZoneAdvisor.AirspaceProximityAssessment airspaceProximity,
      Integer geofenceProximityBufferMeters) {

    public Telemetry {
      flightTrace = flightTrace == null ? List.of() : List.copyOf(flightTrace);
    }

    public Telemetry(
        UUID inspectionId,
        UUID fieldSessionId,
        String missionState,
        String telemetrySource,
        boolean connected,
        String signalState,
        java.time.Instant lastUpdateAt,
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

    public Telemetry(
        UUID inspectionId,
        UUID fieldSessionId,
        String missionState,
        String telemetrySource,
        boolean connected,
        java.time.Instant lastUpdateAt,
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

    public Telemetry withAirspaceContext(
        AirspaceZoneAdvisor.AirspaceProximityAssessment assessment, int bufferMeters) {
      return new Telemetry(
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
          flightTrace,
          assessment,
          bufferMeters);
    }
  }

  record FlightTracePoint(
      double latitude,
      double longitude,
      Double altitudeMeters,
      Double groundSpeedMps,
      Double headingDeg,
      Integer batteryPercent,
      String flightMode,
      Integer waypoint,
      java.time.Instant recordedAt) {
    public FlightTracePoint(
        double latitude,
        double longitude,
        Double altitudeMeters,
        Double groundSpeedMps,
        Double headingDeg,
        Integer waypoint,
        java.time.Instant recordedAt) {
      this(
          latitude,
          longitude,
          altitudeMeters,
          groundSpeedMps,
          headingDeg,
          null,
          null,
          waypoint,
          recordedAt);
    }
  }

  record FlightDebugSummary(
      Double minVoltageV,
      Double maxCurrentA,
      Double minHdop,
      Double maxHdop,
      Double maxVibrationX,
      Double maxVibrationY,
      Double maxVibrationZ,
      Long totalClipping,
      Double maxCompassVariance,
      Double maxPosHorizVariance,
      Integer ch1Min,
      Integer ch1Max,
      Integer ch2Min,
      Integer ch2Max,
      Double minBoardVoltageV,
      Integer minRadioTxBuf,
      Integer maxRadioRxErrors) {}

  record FlightDebugEvent(
      java.time.Instant recordedAt, String category, String severity, String message) {}

  record FlightDebugSample(
      java.time.Instant recordedAt,
      String flightMode,
      Boolean armed,
      Double batteryVoltageV,
      Double batteryCurrentA,
      Integer batteryPercent,
      Integer gpsFixType,
      Integer satellitesVisible,
      Double hdop,
      Double rollDeg,
      Double pitchDeg,
      Double yawDeg,
      Integer rcCh1,
      Integer rcCh2,
      Integer rcCh3,
      Integer rcCh4,
      Integer rcCh5,
      Integer rcCh8,
      Integer rcRssi,
      Integer servo3,
      Integer servo4,
      Integer servo5,
      Integer servo6,
      Double vibrationX,
      Double vibrationY,
      Double vibrationZ,
      Long clippingTotal,
      Double ekfCompassVariance,
      Double ekfPosHorizVariance,
      Double ekfPosVertVariance,
      Double boardVoltageV,
      Integer servo1,
      Integer servo2,
      Integer radioRssi,
      Integer radioRemRssi,
      Integer radioTxBuf,
      Integer radioRxErrors,
      Double ekfVelocityVariance) {}

  record FlightDebugLog(
      String bridgeSource,
      Integer framesIngested,
      FlightDebugSummary summary,
      List<FlightDebugEvent> events,
      List<FlightDebugSample> samples) {

    public FlightDebugLog {
      events = events == null ? List.of() : List.copyOf(events);
      samples = samples == null ? List.of() : List.copyOf(samples);
    }
  }

  record FlightReport(
      UUID inspectionId,
      UUID fieldSessionId,
      String telemetrySource,
      java.time.Instant startedAt,
      java.time.Instant endedAt,
      Integer durationSeconds,
      Double distanceFlownMeters,
      Double maxAltitudeMeters,
      Integer startBatteryPercent,
      Integer endBatteryPercent,
      String finalState,
      String note,
      List<FlightTracePoint> flightTrace,
      UUID flightVideoEvidenceId,
      FlightDebugLog debugLog) {

    public FlightReport(
        UUID inspectionId,
        UUID fieldSessionId,
        String telemetrySource,
        java.time.Instant startedAt,
        java.time.Instant endedAt,
        Integer durationSeconds,
        Double distanceFlownMeters,
        Double maxAltitudeMeters,
        Integer startBatteryPercent,
        Integer endBatteryPercent,
        String finalState,
        String note,
        List<FlightTracePoint> flightTrace,
        UUID flightVideoEvidenceId) {
      this(
          inspectionId,
          fieldSessionId,
          telemetrySource,
          startedAt,
          endedAt,
          durationSeconds,
          distanceFlownMeters,
          maxAltitudeMeters,
          startBatteryPercent,
          endBatteryPercent,
          finalState,
          note,
          flightTrace,
          flightVideoEvidenceId,
          null);
    }

    public FlightReport(
        UUID inspectionId,
        UUID fieldSessionId,
        String telemetrySource,
        java.time.Instant startedAt,
        java.time.Instant endedAt,
        Integer durationSeconds,
        Double distanceFlownMeters,
        Double maxAltitudeMeters,
        Integer startBatteryPercent,
        Integer endBatteryPercent,
        String finalState,
        String note) {
      this(
          inspectionId,
          fieldSessionId,
          telemetrySource,
          startedAt,
          endedAt,
          durationSeconds,
          distanceFlownMeters,
          maxAltitudeMeters,
          startBatteryPercent,
          endBatteryPercent,
          finalState,
          note,
          List.of(),
          null,
          null);
    }
  }
}
