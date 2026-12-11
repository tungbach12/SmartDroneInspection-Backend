package com.smartdroneinspection.infrastructure.dronehub;

import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.inspections.spi.TelemetryFrameObserver;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import tools.jackson.databind.ObjectMapper;

/**
 * Per-session in-memory store for live MAVLink telemetry streamed from Inspector companion bridges
 * over authenticated WebSockets. Each (inspectionId, fieldSessionId) slot is isolated so multiple
 * Inspectors can stream concurrently without colliding on a single UDP listener.
 */
class RemoteTelemetrySessionStore {

  static final long STALE_SECONDS = 5L;
  static final long DISCONNECT_SECONDS = 15L;
  private static final int MAX_TRACE_POINTS = 5000;
  private static final int MAX_DEBUG_EVENTS = 500;
  private static final int MAX_DEBUG_SAMPLES = 1800;
  private static final long DEBUG_SAMPLE_INTERVAL_MS = 1_000L;
  private static final int SEND_TIME_LIMIT_MS = 5_000;
  private static final int BUFFER_SIZE_LIMIT_BYTES = 128 * 1024;
  private static final Duration ABANDONED_TTL = Duration.ofHours(12);
  private static final Logger log = LoggerFactory.getLogger(RemoteTelemetrySessionStore.class);

  record SessionKey(UUID inspectionId, UUID fieldSessionId) {}

  record DebugEventFrame(Instant recordedAt, String category, String severity, String message) {}

  record DebugTelemetryFrame(
      String mavlinkSource,
      Double batteryVoltageV,
      Double batteryCurrentA,
      Double hdop,
      Double vdop,
      Double rollDeg,
      Double pitchDeg,
      Double yawDeg,
      List<Integer> rcChannels,
      Integer rcRssi,
      List<Integer> servoOutputs,
      Double vibrationX,
      Double vibrationY,
      Double vibrationZ,
      Long clipping0,
      Long clipping1,
      Long clipping2,
      Integer ekfFlags,
      Double ekfCompassVariance,
      Double ekfPosHorizVariance,
      Double ekfPosVertVariance,
      Double ekfVelocityVariance,
      Double boardVoltageV,
      Integer radioRssi,
      Integer radioRemRssi,
      Integer radioTxBuf,
      Integer radioRxErrors) {

    DebugTelemetryFrame(
        String mavlinkSource,
        Double batteryVoltageV,
        Double batteryCurrentA,
        Double hdop,
        Double vdop,
        Double rollDeg,
        Double pitchDeg,
        Double yawDeg,
        List<Integer> rcChannels,
        Integer rcRssi,
        List<Integer> servoOutputs,
        Double vibrationX,
        Double vibrationY,
        Double vibrationZ,
        Long clipping0,
        Long clipping1,
        Long clipping2,
        Integer ekfFlags,
        Double ekfCompassVariance,
        Double ekfPosHorizVariance,
        Double ekfPosVertVariance,
        Double ekfVelocityVariance) {
      this(
          mavlinkSource,
          batteryVoltageV,
          batteryCurrentA,
          hdop,
          vdop,
          rollDeg,
          pitchDeg,
          yawDeg,
          rcChannels,
          rcRssi,
          servoOutputs,
          vibrationX,
          vibrationY,
          vibrationZ,
          clipping0,
          clipping1,
          clipping2,
          ekfFlags,
          ekfCompassVariance,
          ekfPosHorizVariance,
          ekfPosVertVariance,
          ekfVelocityVariance,
          null,
          null,
          null,
          null,
          null);
    }
  }

  record TelemetryFrame(
      boolean connected,
      String signalState,
      Double latitude,
      Double longitude,
      Double altitudeMeters,
      Double groundSpeedMps,
      Double headingDeg,
      Integer batteryPercent,
      Integer gpsFixType,
      Integer satellitesVisible,
      String flightMode,
      Boolean armed,
      Integer currentWaypoint,
      DebugTelemetryFrame debug,
      List<DebugEventFrame> debugEvents) {

    TelemetryFrame(
        boolean connected,
        String signalState,
        Double latitude,
        Double longitude,
        Double altitudeMeters,
        Double groundSpeedMps,
        Double headingDeg,
        Integer batteryPercent,
        Integer gpsFixType,
        Integer satellitesVisible,
        String flightMode,
        Boolean armed,
        Integer currentWaypoint) {
      this(
          connected,
          signalState,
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
          null,
          List.of());
    }

    TelemetryFrame(
        boolean connected,
        Double latitude,
        Double longitude,
        Double altitudeMeters,
        Double groundSpeedMps,
        Double headingDeg,
        Integer batteryPercent,
        String flightMode,
        Boolean armed,
        Integer currentWaypoint) {
      this(
          connected,
          connected ? "CONNECTED" : "DISCONNECTED",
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
          null,
          List.of());
    }
  }

  private record AcceptedCoordinate(double latitude, double longitude, Double altitudeMeters) {}

  private final ObjectMapper objectMapper;
  private final ObjectProvider<TelemetryFrameObserver> frameObserverProvider;
  private final ConcurrentHashMap<SessionKey, RemoteMission> sessions = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, SessionKey> resumeTokens = new ConcurrentHashMap<>();

  RemoteTelemetrySessionStore(ObjectMapper objectMapper) {
    this(objectMapper, null);
  }

  RemoteTelemetrySessionStore(
      ObjectMapper objectMapper, ObjectProvider<TelemetryFrameObserver> frameObserverProvider) {
    this.objectMapper = objectMapper;
    this.frameObserverProvider = frameObserverProvider;
  }

  void prepareSession(UUID inspectionId, UUID fieldSessionId) {
    pruneStale();
    SessionKey key = new SessionKey(inspectionId, fieldSessionId);
    RemoteMission next =
        new RemoteMission(inspectionId, fieldSessionId, UUID.randomUUID().toString());
    RemoteMission previous = sessions.put(key, next);
    resumeTokens.put(next.resumeToken, key);
    if (previous != null) {
      resumeTokens.remove(previous.resumeToken);
      previous.closeSocket("SESSION_REPLACED", "A newer telemetry session started");
    }
  }

  void clearSession(UUID inspectionId, UUID fieldSessionId) {
    SessionKey key = new SessionKey(inspectionId, fieldSessionId);
    RemoteMission removed = sessions.remove(key);
    if (removed != null) {
      resumeTokens.remove(removed.resumeToken);
      removed.closeSocket("SESSION_CLEARED", "Telemetry session cleared");
    }
  }

  boolean hasSession(UUID inspectionId, UUID fieldSessionId) {
    return sessions.containsKey(new SessionKey(inspectionId, fieldSessionId));
  }

  Optional<SessionKey> resolveResumeToken(String token) {
    if (token == null || token.isBlank()) {
      return Optional.empty();
    }
    SessionKey key = resumeTokens.get(token.trim());
    if (key == null) {
      return Optional.empty();
    }
    RemoteMission mission = sessions.get(key);
    if (mission == null || mission.isCompleted()) {
      resumeTokens.remove(token.trim());
      return Optional.empty();
    }
    return Optional.of(key);
  }

  String attachWebSocket(UUID inspectionId, UUID fieldSessionId, WebSocketSession rawSession) {
    SessionKey key = new SessionKey(inspectionId, fieldSessionId);
    RemoteMission mission =
        sessions.computeIfAbsent(
            key,
            k -> {
              RemoteMission created =
                  new RemoteMission(
                      k.inspectionId(), k.fieldSessionId(), UUID.randomUUID().toString());
              resumeTokens.put(created.resumeToken, k);
              return created;
            });
    return mission.attachSocket(rawSession);
  }

  void detachWebSocket(UUID inspectionId, UUID fieldSessionId, String webSocketSessionId) {
    RemoteMission mission = sessions.get(new SessionKey(inspectionId, fieldSessionId));
    if (mission != null) {
      mission.detachSocket(webSocketSessionId);
    }
  }

  void recordTelemetry(UUID inspectionId, UUID fieldSessionId, TelemetryFrame frame) {
    recordTelemetry(inspectionId, fieldSessionId, frame, Instant.now());
  }

  void recordTelemetry(UUID inspectionId, UUID fieldSessionId, TelemetryFrame frame, Instant now) {
    RemoteMission mission = sessions.get(new SessionKey(inspectionId, fieldSessionId));
    if (mission == null) {
      return;
    }
    AcceptedCoordinate accepted = mission.apply(frame, now);
    if (frameObserverProvider != null) {
      TelemetryFrameObserver observer = frameObserverProvider.getIfAvailable();
      if (observer != null) {
        try {
          if (accepted != null) {
            observer.onLiveTelemetry(mission.snapshot(now));
          } else if (frame.connected()) {
            observer.onLiveTelemetry(mission.snapshot(now));
          }
        } catch (Exception ex) {
          log.warn(
              "TelemetryFrameObserver failed for inspection {}: {}", inspectionId, ex.getMessage());
        }
      }
    }
  }

  SmartDroneHubPort.Telemetry telemetry(UUID inspectionId, UUID fieldSessionId) {
    return telemetry(inspectionId, fieldSessionId, Instant.now());
  }

  SmartDroneHubPort.Telemetry telemetry(UUID inspectionId, UUID fieldSessionId, Instant now) {
    RemoteMission mission = sessions.get(new SessionKey(inspectionId, fieldSessionId));
    if (mission == null) {
      throw new SmartDroneHubUnavailableException("Remote telemetry mission was not found");
    }
    return mission.snapshot(now);
  }

  SmartDroneHubPort.FlightReport flightReport(
      UUID inspectionId, UUID fieldSessionId, Instant endedAt) {
    RemoteMission mission = sessions.get(new SessionKey(inspectionId, fieldSessionId));
    if (mission == null) {
      throw new SmartDroneHubUnavailableException("Remote telemetry mission was not found");
    }
    SmartDroneHubPort.FlightReport report = mission.freezeReport(endedAt, Instant.now());
    resumeTokens.remove(mission.resumeToken);
    mission.closeSocket("SESSION_COMPLETED", "Flight telemetry completed");
    return report;
  }

  private void pruneStale() {
    Instant cutoff = Instant.now().minus(ABANDONED_TTL);
    sessions
        .entrySet()
        .removeIf(
            entry -> {
              RemoteMission m = entry.getValue();
              if (m.startedAt.isBefore(cutoff)) {
                resumeTokens.remove(m.resumeToken);
                return true;
              }
              return false;
            });
  }

  private final class RemoteMission {
    private final UUID inspectionId;
    private final UUID fieldSessionId;
    private final String resumeToken;
    private final Instant startedAt = Instant.now();
    private final List<SmartDroneHubPort.FlightTracePoint> flightTrace = new ArrayList<>();

    private WebSocketSession activeSocket;
    private Instant lastHeartbeatAt;
    private Instant lastGpsAt;
    private boolean linkConnected;
    private String lastSignalState = "DISCONNECTED";
    private boolean hasBeenArmed;
    private Double lastLat;
    private Double lastLon;
    private Double altitudeMeters;
    private Double groundSpeedMps;
    private Double headingDeg;
    private Integer batteryPercent;
    private Integer gpsFixType;
    private Integer satellitesVisible;
    private Integer startBatteryPercent;
    private Integer endBatteryPercent;
    private String flightMode;
    private Boolean armed;
    private Integer currentWaypoint;
    private double distanceFlownMeters;
    private Double maxAltitudeMeters;
    private Instant closedAt;
    private SmartDroneHubPort.FlightReport frozenReport;

    private final List<SmartDroneHubPort.FlightDebugEvent> debugEvents = new ArrayList<>();
    private final List<SmartDroneHubPort.FlightDebugSample> debugSamples = new ArrayList<>();
    private String bridgeSource;
    private int framesIngested;
    private boolean hasRichDebugPayload;
    private Instant lastDebugSampleAt;
    private String lastLoggedMode;
    private Boolean lastLoggedArmed;
    private String lastLoggedSignal;
    private Instant lastVibeWarnAt;
    private Instant lastEkfWarnAt;
    private Instant lastPowerWarnAt;
    private Instant lastRadioWarnAt;
    private Double minVoltageV;
    private Double minBoardVoltageV;
    private Double maxCurrentA;
    private Double minHdop;
    private Double maxHdop;
    private Double maxVibrationX;
    private Double maxVibrationY;
    private Double maxVibrationZ;
    private Long maxClippingTotal;
    private Double maxCompassVariance;
    private Double maxPosHorizVariance;
    private Integer minRadioTxBuf;
    private Integer maxRadioRxErrors;
    private Integer ch1Min;
    private Integer ch1Max;
    private Integer ch2Min;
    private Integer ch2Max;

    private RemoteMission(UUID inspectionId, UUID fieldSessionId, String resumeToken) {
      this.inspectionId = inspectionId;
      this.fieldSessionId = fieldSessionId;
      this.resumeToken = resumeToken;
    }

    synchronized boolean isCompleted() {
      return frozenReport != null || closedAt != null;
    }

    synchronized String attachSocket(WebSocketSession rawSession) {
      if (activeSocket != null && !activeSocket.getId().equals(rawSession.getId())) {
        sendControl(activeSocket, "SESSION_REPLACED", "Superseded by another connection");
        closeQuietly(activeSocket);
      }
      activeSocket =
          new ConcurrentWebSocketSessionDecorator(
              rawSession, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT_BYTES);
      return resumeToken;
    }

    synchronized void detachSocket(String wsId) {
      if (activeSocket != null && activeSocket.getId().equals(wsId)) {
        activeSocket = null;
        linkConnected = false;
      }
    }

    synchronized void closeSocket(String eventType, String message) {
      if (activeSocket != null) {
        sendControl(activeSocket, eventType, message);
        closeQuietly(activeSocket);
        activeSocket = null;
      }
      linkConnected = false;
    }

    synchronized AcceptedCoordinate apply(TelemetryFrame frame, Instant now) {
      if (frozenReport != null || closedAt != null) {
        return null;
      }
      framesIngested++;
      appendIncomingDebugEvents(frame.debugEvents(), now);
      if (frame.debug() != null) {
        hasRichDebugPayload = true;
        if (frame.debug().mavlinkSource() != null && !frame.debug().mavlinkSource().isBlank()) {
          bridgeSource = frame.debug().mavlinkSource().trim();
        }
      }
      linkConnected = frame.connected();
      if (!frame.connected()) {
        if (!"DISCONNECTED".equals(lastSignalState)) {
          recordSignalTransition("DISCONNECTED", now);
        }
        lastSignalState = "DISCONNECTED";
        return null;
      }
      String nextSignal =
          "DEGRADED".equalsIgnoreCase(frame.signalState()) ? "DEGRADED" : "CONNECTED";
      if (!nextSignal.equals(lastLoggedSignal)) {
        recordSignalTransition(nextSignal, now);
      }
      lastSignalState = nextSignal;
      lastHeartbeatAt = now;
      boolean modeChanged = false;
      boolean armedChanged = false;
      if (frame.flightMode() != null && !frame.flightMode().isBlank()) {
        String nextMode = frame.flightMode().trim();
        if (!nextMode.equals(lastLoggedMode)) {
          modeChanged = true;
          lastLoggedMode = nextMode;
          appendDebugEvent(now, "MODE_CHANGE", "INFO", "Flight mode -> " + nextMode);
        }
        flightMode = nextMode;
      }
      if (frame.armed() != null) {
        if (!frame.armed().equals(lastLoggedArmed)) {
          armedChanged = true;
          lastLoggedArmed = frame.armed();
          appendDebugEvent(
              now,
              "ARM_CHANGE",
              Boolean.TRUE.equals(frame.armed()) ? "NOTICE" : "INFO",
              Boolean.TRUE.equals(frame.armed()) ? "Motors ARMED" : "Motors DISARMED");
        }
        armed = frame.armed();
        if (Boolean.TRUE.equals(frame.armed())) {
          hasBeenArmed = true;
        }
      }
      if (frame.currentWaypoint() != null) {
        currentWaypoint = frame.currentWaypoint();
      }
      if (frame.altitudeMeters() != null && Double.isFinite(frame.altitudeMeters())) {
        altitudeMeters = round2(frame.altitudeMeters());
        maxAltitudeMeters =
            maxAltitudeMeters == null
                ? Math.max(0.0, frame.altitudeMeters())
                : Math.max(maxAltitudeMeters, frame.altitudeMeters());
      }
      if (frame.groundSpeedMps() != null && Double.isFinite(frame.groundSpeedMps())) {
        groundSpeedMps = round2(frame.groundSpeedMps());
      }
      if (frame.headingDeg() != null && Double.isFinite(frame.headingDeg())) {
        headingDeg = round1(frame.headingDeg());
      }
      if (frame.batteryPercent() != null && frame.batteryPercent() >= 0) {
        batteryPercent = frame.batteryPercent();
        if (startBatteryPercent == null) {
          startBatteryPercent = batteryPercent;
        }
        endBatteryPercent = batteryPercent;
      }
      if (frame.gpsFixType() != null) {
        gpsFixType = frame.gpsFixType();
      }
      if (frame.satellitesVisible() != null) {
        satellitesVisible = frame.satellitesVisible();
      }
      recordDebugTelemetry(frame.debug(), modeChanged || armedChanged, now);
      if (isValidGps(frame.latitude(), frame.longitude())) {
        double lat = frame.latitude();
        double lon = frame.longitude();
        if (lastLat != null && lastLon != null) {
          double stepMeters = haversineMeters(lastLat, lastLon, lat, lon);
          double elapsedSec =
              lastGpsAt != null
                  ? Math.max(1.0, Duration.between(lastGpsAt, now).toMillis() / 1000.0)
                  : 1.0;
          if (stepMeters > 60.0 && (stepMeters / elapsedSec) > 60.0) {
            log.warn(
                "Rejected GPS spike for inspection {} ({}m in {}s)",
                inspectionId,
                round2(stepMeters),
                round2(elapsedSec));
            return null;
          }
          distanceFlownMeters += stepMeters;
        }
        lastLat = lat;
        lastLon = lon;
        lastGpsAt = now;
        recordTracePoint(lat, lon, now);
        return new AcceptedCoordinate(lat, lon, altitudeMeters);
      }
      return null;
    }

    private void recordTracePoint(double lat, double lon, Instant now) {
      if (flightTrace.size() >= MAX_TRACE_POINTS) {
        return;
      }
      boolean shouldAppend;
      if (flightTrace.isEmpty()) {
        shouldAppend = true;
      } else {
        SmartDroneHubPort.FlightTracePoint last = flightTrace.get(flightTrace.size() - 1);
        double elapsedSeconds = Duration.between(last.recordedAt(), now).toMillis() / 1000.0;
        double lastAlt = last.altitudeMeters() != null ? last.altitudeMeters() : 0.0;
        double curAlt = altitudeMeters != null ? altitudeMeters : 0.0;
        double curSpeed = groundSpeedMps != null ? groundSpeedMps : 0.0;
        shouldAppend =
            Math.abs(last.latitude() - lat) > 2.5e-5
                || Math.abs(last.longitude() - lon) > 2.5e-5
                || Math.abs(lastAlt - curAlt) > 0.5
                || (elapsedSeconds >= 3.0 && (curAlt > 0.3 || curSpeed >= 0.5));
      }
      if (shouldAppend) {
        flightTrace.add(
            new SmartDroneHubPort.FlightTracePoint(
                lat,
                lon,
                altitudeMeters,
                groundSpeedMps,
                headingDeg,
                batteryPercent,
                flightMode,
                currentWaypoint,
                now));
      }
    }

    synchronized SmartDroneHubPort.Telemetry snapshot(Instant now) {
      String signalState = resolveSignalState(now);
      boolean connected = !"DISCONNECTED".equals(signalState);
      String missionState = resolveMissionState(connected);
      int traceSize = flightTrace.size();
      List<SmartDroneHubPort.FlightTracePoint> recentTrace =
          traceSize <= 500
              ? List.copyOf(flightTrace)
              : List.copyOf(flightTrace.subList(traceSize - 500, traceSize));
      return new SmartDroneHubPort.Telemetry(
          inspectionId,
          fieldSessionId,
          missionState,
          "MISSION_PLANNER_MAVLINK",
          connected,
          signalState,
          connected ? lastHeartbeatAt : null,
          connected && lastLat != null
              ? BigDecimal.valueOf(lastLat).setScale(6, RoundingMode.HALF_UP)
              : null,
          connected && lastLon != null
              ? BigDecimal.valueOf(lastLon).setScale(6, RoundingMode.HALF_UP)
              : null,
          connected ? altitudeMeters : null,
          connected ? groundSpeedMps : null,
          connected ? headingDeg : null,
          connected ? batteryPercent : null,
          connected ? gpsFixType : null,
          connected ? satellitesVisible : null,
          connected ? flightMode : null,
          connected ? armed : null,
          connected ? currentWaypoint : null,
          round2(distanceFlownMeters),
          recentTrace,
          null,
          null);
    }

    synchronized SmartDroneHubPort.FlightReport freezeReport(Instant endedAt, Instant now) {
      if (frozenReport != null) {
        return frozenReport;
      }
      Instant resolvedEnd = endedAt != null ? endedAt : (closedAt != null ? closedAt : now);
      closedAt = resolvedEnd;
      boolean connected = isLiveConnected(now);
      String finalState = resolveMissionState(connected);
      int durationSec = (int) Math.max(0L, Duration.between(startedAt, resolvedEnd).getSeconds());
      frozenReport =
          new SmartDroneHubPort.FlightReport(
              inspectionId,
              fieldSessionId,
              "MISSION_PLANNER_MAVLINK",
              startedAt,
              resolvedEnd,
              durationSec,
              round2(distanceFlownMeters),
              maxAltitudeMeters != null ? round2(maxAltitudeMeters) : null,
              startBatteryPercent,
              endBatteryPercent != null ? endBatteryPercent : batteryPercent,
              finalState,
              "Telemetry is live MAVLink data.",
              List.copyOf(flightTrace),
              null,
              buildDebugLog());
      return frozenReport;
    }

    private void appendIncomingDebugEvents(List<DebugEventFrame> incoming, Instant fallbackTime) {
      if (incoming == null || incoming.isEmpty()) {
        return;
      }
      for (DebugEventFrame ev : incoming) {
        if (ev == null || ev.message() == null || ev.message().isBlank()) {
          continue;
        }
        appendDebugEvent(
            ev.recordedAt() != null ? ev.recordedAt() : fallbackTime,
            ev.category() != null && !ev.category().isBlank() ? ev.category().trim() : "STATUSTEXT",
            ev.severity() != null && !ev.severity().isBlank() ? ev.severity().trim() : "INFO",
            ev.message().trim());
      }
    }

    private void recordSignalTransition(String nextSignal, Instant now) {
      lastLoggedSignal = nextSignal;
      String severity = "CONNECTED".equals(nextSignal) ? "INFO" : "WARNING";
      appendDebugEvent(now, "LINK_EVENT", severity, "Telemetry signal -> " + nextSignal);
    }

    private void appendDebugEvent(
        Instant recordedAt, String category, String severity, String message) {
      if (debugEvents.size() >= MAX_DEBUG_EVENTS) {
        return;
      }
      debugEvents.add(
          new SmartDroneHubPort.FlightDebugEvent(recordedAt, category, severity, message));
    }

    private void recordDebugTelemetry(DebugTelemetryFrame dbg, boolean forceSample, Instant now) {
      if (dbg == null && !forceSample) {
        return;
      }
      Long clipTotal = null;
      Integer ch1 = null;
      Integer ch2 = null;
      Integer ch3 = null;
      Integer ch4 = null;
      Integer ch5 = null;
      Integer ch8 = null;
      Integer s1 = null;
      Integer s2 = null;
      Integer s3 = null;
      Integer s4 = null;
      Integer s5 = null;
      Integer s6 = null;
      if (dbg != null) {
        if (dbg.batteryVoltageV() != null && Double.isFinite(dbg.batteryVoltageV())) {
          minVoltageV =
              minVoltageV == null
                  ? dbg.batteryVoltageV()
                  : Math.min(minVoltageV, dbg.batteryVoltageV());
        }
        if (dbg.boardVoltageV() != null && Double.isFinite(dbg.boardVoltageV())) {
          minBoardVoltageV =
              minBoardVoltageV == null
                  ? dbg.boardVoltageV()
                  : Math.min(minBoardVoltageV, dbg.boardVoltageV());
          if (dbg.boardVoltageV() < 4.65
              && (lastPowerWarnAt == null
                  || Duration.between(lastPowerWarnAt, now).getSeconds() >= 5)) {
            lastPowerWarnAt = now;
            appendDebugEvent(
                now,
                "POWER_WARN",
                dbg.boardVoltageV() < 4.45 ? "ERROR" : "WARNING",
                String.format(
                    java.util.Locale.ROOT,
                    "5V FC board rail voltage drop (%.2f V)",
                    dbg.boardVoltageV()));
          }
        }
        if (dbg.radioTxBuf() != null) {
          minRadioTxBuf =
              minRadioTxBuf == null ? dbg.radioTxBuf() : Math.min(minRadioTxBuf, dbg.radioTxBuf());
        }
        if (dbg.radioRxErrors() != null) {
          int prevErr = maxRadioRxErrors != null ? maxRadioRxErrors : 0;
          if (dbg.radioRxErrors() > prevErr
              && (lastRadioWarnAt == null
                  || Duration.between(lastRadioWarnAt, now).getSeconds() >= 5)) {
            lastRadioWarnAt = now;
            appendDebugEvent(
                now,
                "RADIO_WARN",
                "WARNING",
                "Radio packet errors increased (rxerrors=" + dbg.radioRxErrors() + ")");
          }
          maxRadioRxErrors =
              maxRadioRxErrors == null
                  ? dbg.radioRxErrors()
                  : Math.max(maxRadioRxErrors, dbg.radioRxErrors());
        }
        if (dbg.radioTxBuf() != null
            && dbg.radioTxBuf() < 30
            && (lastRadioWarnAt == null
                || Duration.between(lastRadioWarnAt, now).getSeconds() >= 5)) {
          lastRadioWarnAt = now;
          appendDebugEvent(
              now,
              "RADIO_WARN",
              "WARNING",
              "Low radio TX buffer remaining (" + dbg.radioTxBuf() + "%)");
        }
        if (dbg.batteryCurrentA() != null && Double.isFinite(dbg.batteryCurrentA())) {
          maxCurrentA =
              maxCurrentA == null
                  ? dbg.batteryCurrentA()
                  : Math.max(maxCurrentA, dbg.batteryCurrentA());
        }
        if (dbg.hdop() != null && Double.isFinite(dbg.hdop())) {
          minHdop = minHdop == null ? dbg.hdop() : Math.min(minHdop, dbg.hdop());
          maxHdop = maxHdop == null ? dbg.hdop() : Math.max(maxHdop, dbg.hdop());
        }
        if (dbg.vibrationX() != null && Double.isFinite(dbg.vibrationX())) {
          maxVibrationX =
              maxVibrationX == null ? dbg.vibrationX() : Math.max(maxVibrationX, dbg.vibrationX());
        }
        if (dbg.vibrationY() != null && Double.isFinite(dbg.vibrationY())) {
          maxVibrationY =
              maxVibrationY == null ? dbg.vibrationY() : Math.max(maxVibrationY, dbg.vibrationY());
        }
        if (dbg.vibrationZ() != null && Double.isFinite(dbg.vibrationZ())) {
          maxVibrationZ =
              maxVibrationZ == null ? dbg.vibrationZ() : Math.max(maxVibrationZ, dbg.vibrationZ());
        }
        if (dbg.clipping0() != null || dbg.clipping1() != null || dbg.clipping2() != null) {
          long sum =
              (dbg.clipping0() != null ? dbg.clipping0() : 0L)
                  + (dbg.clipping1() != null ? dbg.clipping1() : 0L)
                  + (dbg.clipping2() != null ? dbg.clipping2() : 0L);
          clipTotal = sum;
          long prevMax = maxClippingTotal != null ? maxClippingTotal : 0L;
          if (sum > prevMax) {
            appendDebugEvent(
                now,
                "SENSOR_WARN",
                "WARNING",
                "IMU accelerometer clipping detected (total=" + sum + ")");
          }
          maxClippingTotal = Math.max(prevMax, sum);
        }
        double peakVibe =
            Math.max(
                dbg.vibrationX() != null ? dbg.vibrationX() : 0.0,
                Math.max(
                    dbg.vibrationY() != null ? dbg.vibrationY() : 0.0,
                    dbg.vibrationZ() != null ? dbg.vibrationZ() : 0.0));
        if (peakVibe >= 30.0
            && (lastVibeWarnAt == null
                || Duration.between(lastVibeWarnAt, now).getSeconds() >= 5)) {
          lastVibeWarnAt = now;
          appendDebugEvent(
              now,
              "SENSOR_WARN",
              peakVibe >= 60.0 ? "ERROR" : "WARNING",
              String.format(
                  java.util.Locale.ROOT,
                  "High vibration detected (X=%.1f, Y=%.1f, Z=%.1f m/s^2)",
                  dbg.vibrationX() != null ? dbg.vibrationX() : 0.0,
                  dbg.vibrationY() != null ? dbg.vibrationY() : 0.0,
                  dbg.vibrationZ() != null ? dbg.vibrationZ() : 0.0));
        }
        if (dbg.ekfCompassVariance() != null && Double.isFinite(dbg.ekfCompassVariance())) {
          maxCompassVariance =
              maxCompassVariance == null
                  ? dbg.ekfCompassVariance()
                  : Math.max(maxCompassVariance, dbg.ekfCompassVariance());
          if (dbg.ekfCompassVariance() >= 0.5
              && (lastEkfWarnAt == null
                  || Duration.between(lastEkfWarnAt, now).getSeconds() >= 5)) {
            lastEkfWarnAt = now;
            appendDebugEvent(
                now,
                "EKF_WARN",
                "WARNING",
                String.format(
                    java.util.Locale.ROOT,
                    "High EKF compass variance (%.3f)",
                    dbg.ekfCompassVariance()));
          }
        }
        if (dbg.ekfPosHorizVariance() != null && Double.isFinite(dbg.ekfPosHorizVariance())) {
          maxPosHorizVariance =
              maxPosHorizVariance == null
                  ? dbg.ekfPosHorizVariance()
                  : Math.max(maxPosHorizVariance, dbg.ekfPosHorizVariance());
        }
        ch1 = channelAt(dbg.rcChannels(), 0);
        ch2 = channelAt(dbg.rcChannels(), 1);
        ch3 = channelAt(dbg.rcChannels(), 2);
        ch4 = channelAt(dbg.rcChannels(), 3);
        ch5 = channelAt(dbg.rcChannels(), 4);
        ch8 = channelAt(dbg.rcChannels(), 7);
        if (ch1 != null && ch1 > 0) {
          ch1Min = ch1Min == null ? ch1 : Math.min(ch1Min, ch1);
          ch1Max = ch1Max == null ? ch1 : Math.max(ch1Max, ch1);
        }
        if (ch2 != null && ch2 > 0) {
          ch2Min = ch2Min == null ? ch2 : Math.min(ch2Min, ch2);
          ch2Max = ch2Max == null ? ch2 : Math.max(ch2Max, ch2);
        }
        s1 = channelAt(dbg.servoOutputs(), 0);
        s2 = channelAt(dbg.servoOutputs(), 1);
        s3 = channelAt(dbg.servoOutputs(), 2);
        s4 = channelAt(dbg.servoOutputs(), 3);
        s5 = channelAt(dbg.servoOutputs(), 4);
        s6 = channelAt(dbg.servoOutputs(), 5);
      }

      boolean intervalElapsed =
          lastDebugSampleAt == null
              || Duration.between(lastDebugSampleAt, now).toMillis() >= DEBUG_SAMPLE_INTERVAL_MS;
      if ((forceSample || intervalElapsed) && debugSamples.size() < MAX_DEBUG_SAMPLES) {
        lastDebugSampleAt = now;
        debugSamples.add(
            new SmartDroneHubPort.FlightDebugSample(
                now,
                flightMode,
                armed,
                dbg != null ? dbg.batteryVoltageV() : null,
                dbg != null ? dbg.batteryCurrentA() : null,
                batteryPercent,
                gpsFixType,
                satellitesVisible,
                dbg != null ? dbg.hdop() : null,
                dbg != null ? dbg.rollDeg() : null,
                dbg != null ? dbg.pitchDeg() : null,
                dbg != null ? dbg.yawDeg() : null,
                ch1,
                ch2,
                ch3,
                ch4,
                ch5,
                ch8,
                dbg != null ? dbg.rcRssi() : null,
                s3,
                s4,
                s5,
                s6,
                dbg != null ? dbg.vibrationX() : null,
                dbg != null ? dbg.vibrationY() : null,
                dbg != null ? dbg.vibrationZ() : null,
                clipTotal,
                dbg != null ? dbg.ekfCompassVariance() : null,
                dbg != null ? dbg.ekfPosHorizVariance() : null,
                dbg != null ? dbg.ekfPosVertVariance() : null,
                dbg != null ? dbg.boardVoltageV() : null,
                s1,
                s2,
                dbg != null ? dbg.radioRssi() : null,
                dbg != null ? dbg.radioRemRssi() : null,
                dbg != null ? dbg.radioTxBuf() : null,
                dbg != null ? dbg.radioRxErrors() : null,
                dbg != null ? dbg.ekfVelocityVariance() : null));
      }
    }

    private SmartDroneHubPort.FlightDebugLog buildDebugLog() {
      if (!hasRichDebugPayload && debugEvents.isEmpty() && debugSamples.isEmpty()) {
        return null;
      }
      SmartDroneHubPort.FlightDebugSummary summary =
          new SmartDroneHubPort.FlightDebugSummary(
              minVoltageV,
              maxCurrentA,
              minHdop,
              maxHdop,
              maxVibrationX,
              maxVibrationY,
              maxVibrationZ,
              maxClippingTotal,
              maxCompassVariance,
              maxPosHorizVariance,
              ch1Min,
              ch1Max,
              ch2Min,
              ch2Max,
              minBoardVoltageV,
              minRadioTxBuf,
              maxRadioRxErrors);
      return new SmartDroneHubPort.FlightDebugLog(
          bridgeSource, framesIngested, summary, debugEvents, debugSamples);
    }

    private static Integer channelAt(List<Integer> values, int index) {
      if (values == null || index < 0 || index >= values.size()) {
        return null;
      }
      return values.get(index);
    }

    private boolean isLiveConnected(Instant now) {
      return !"DISCONNECTED".equals(resolveSignalState(now));
    }

    private String resolveSignalState(Instant now) {
      if (!linkConnected
          || lastHeartbeatAt == null
          || lastHeartbeatAt.plusSeconds(DISCONNECT_SECONDS).isBefore(now)) {
        return "DISCONNECTED";
      }
      if ("DEGRADED".equalsIgnoreCase(lastSignalState)
          || lastHeartbeatAt.plusSeconds(STALE_SECONDS).isBefore(now)) {
        return "DEGRADED";
      }
      return "CONNECTED";
    }

    private String resolveMissionState(boolean connected) {
      if (frozenReport != null) {
        return frozenReport.finalState();
      }
      if (!connected) {
        return "READY";
      }
      if (flightMode != null) {
        String upper = flightMode.toUpperCase();
        if (upper.contains("RTL") || upper.contains("LAND")) {
          return "RETURNING";
        }
      }
      if (Boolean.TRUE.equals(armed)) {
        return "IN_FLIGHT";
      }
      if (Boolean.FALSE.equals(armed)) {
        return hasBeenArmed ? "LANDED" : "READY";
      }
      return "IN_FLIGHT";
    }

    private void sendControl(WebSocketSession target, String type, String message) {
      if (!target.isOpen()) {
        return;
      }
      try {
        String json = objectMapper.writeValueAsString(Map.of("type", type, "message", message));
        target.sendMessage(new TextMessage(json));
      } catch (Exception ex) {
        log.debug(
            "Failed sending control frame {} to {}: {}", type, target.getId(), ex.getMessage());
      }
    }

    private void closeQuietly(WebSocketSession target) {
      try {
        if (target.isOpen()) {
          target.close(CloseStatus.NORMAL);
        }
      } catch (IOException ex) {
        log.debug("Ignoring socket close error on {}: {}", target.getId(), ex.getMessage());
      }
    }
  }

  private static boolean isValidGps(Double lat, Double lon) {
    if (lat == null || lon == null || !Double.isFinite(lat) || !Double.isFinite(lon)) {
      return false;
    }
    if (Math.abs(lat) > 90.0 || Math.abs(lon) > 180.0) {
      return false;
    }
    return !(Math.abs(lat) < 1e-6 && Math.abs(lon) < 1e-6);
  }

  private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double radius = 6_371_000.0;
    double p1 = Math.toRadians(lat1);
    double p2 = Math.toRadians(lat2);
    double dp = Math.toRadians(lat2 - lat1);
    double dl = Math.toRadians(lon2 - lon1);
    double a =
        Math.sin(dp / 2) * Math.sin(dp / 2)
            + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
    return radius * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
  }

  private static double round1(double value) {
    return Math.round(value * 10.0) / 10.0;
  }

  private static double round2(double value) {
    return Math.round(value * 100.0) / 100.0;
  }
}
