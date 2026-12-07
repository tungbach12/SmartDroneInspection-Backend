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
  private static final int SEND_TIME_LIMIT_MS = 5_000;
  private static final int BUFFER_SIZE_LIMIT_BYTES = 128 * 1024;
  private static final Duration ABANDONED_TTL = Duration.ofHours(12);
  private static final Logger log = LoggerFactory.getLogger(RemoteTelemetrySessionStore.class);

  record SessionKey(UUID inspectionId, UUID fieldSessionId) {}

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
      Integer currentWaypoint) {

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
          currentWaypoint);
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
      linkConnected = frame.connected();
      if (!frame.connected()) {
        lastSignalState = "DISCONNECTED";
        return null;
      }
      lastSignalState = "DEGRADED".equalsIgnoreCase(frame.signalState()) ? "DEGRADED" : "CONNECTED";
      lastHeartbeatAt = now;
      if (frame.flightMode() != null && !frame.flightMode().isBlank()) {
        flightMode = frame.flightMode().trim();
      }
      if (frame.armed() != null) {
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
              null);
      return frozenReport;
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
