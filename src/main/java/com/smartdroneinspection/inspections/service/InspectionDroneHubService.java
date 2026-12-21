package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.inspections.api.dto.request.CreateFieldSessionFlightRequest;
import com.smartdroneinspection.inspections.api.dto.response.EvidenceResponse;
import com.smartdroneinspection.inspections.api.dto.response.FieldSessionFlightResponse;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.FieldSessionFlight;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.repository.FieldSessionFlightRepository;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.spi.InspectionReportAccess;
import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tenant- and assignment-scoped bridge from an Inspector session to telemetry-only SmartDroneHub.
 */
@Service
public class InspectionDroneHubService {

  private final InspectionRepository inspections;
  private final FieldSessionRepository sessions;
  private final FieldSessionFlightRepository flights;
  private final AssetRepository assets;
  private final UserAccess userAccess;
  private final SmartDroneHubPort hub;
  private final EvidenceService evidenceService;
  private final FlightLogParser flightLogParser;
  private final InspectionReportAccess reportAccess;
  private final FlightAirspaceMonitorService airspaceMonitor;
  private final ConcurrentHashMap<UUID, ActiveHubStream> activeHubStreams =
      new ConcurrentHashMap<>();
  private AirspaceZoneAdvisor airspaceAdvisor;
  private PlatformOperationsPolicyPort operationsPolicy;
  private java.util.Optional<com.smartdroneinspection.shared.api.PlatformAuditPort> auditPort =
      java.util.Optional.empty();

  @Autowired
  void setAuditPort(
      java.util.Optional<com.smartdroneinspection.shared.api.PlatformAuditPort> auditPort) {
    this.auditPort = auditPort != null ? auditPort : java.util.Optional.empty();
  }

  @Autowired
  void setAirspacePolicyPorts(
      ObjectProvider<AirspaceZoneAdvisor> airspaceAdvisorProvider,
      ObjectProvider<PlatformOperationsPolicyPort> operationsPolicyProvider) {
    this.airspaceAdvisor =
        airspaceAdvisorProvider != null ? airspaceAdvisorProvider.getIfAvailable() : null;
    this.operationsPolicy =
        operationsPolicyProvider != null ? operationsPolicyProvider.getIfAvailable() : null;
  }

  public InspectionDroneHubService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      AssetRepository assets,
      UserAccess userAccess,
      SmartDroneHubPort hub) {
    this(inspections, sessions, assets, userAccess, hub, null, null, null, null, null);
  }

  public InspectionDroneHubService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      AssetRepository assets,
      UserAccess userAccess,
      SmartDroneHubPort hub,
      EvidenceService evidenceService,
      FlightLogParser flightLogParser) {
    this(
        inspections,
        sessions,
        assets,
        userAccess,
        hub,
        evidenceService,
        flightLogParser,
        null,
        null,
        null);
  }

  public InspectionDroneHubService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      AssetRepository assets,
      UserAccess userAccess,
      SmartDroneHubPort hub,
      EvidenceService evidenceService,
      FlightLogParser flightLogParser,
      FieldSessionFlightRepository flights,
      InspectionReportAccess reportAccess) {
    this(
        inspections,
        sessions,
        assets,
        userAccess,
        hub,
        evidenceService,
        flightLogParser,
        flights,
        reportAccess,
        null);
  }

  @Autowired
  public InspectionDroneHubService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      AssetRepository assets,
      UserAccess userAccess,
      SmartDroneHubPort hub,
      EvidenceService evidenceService,
      FlightLogParser flightLogParser,
      FieldSessionFlightRepository flights,
      InspectionReportAccess reportAccess,
      ObjectProvider<FlightAirspaceMonitorService> airspaceMonitorProvider) {
    this.inspections = inspections;
    this.sessions = sessions;
    this.assets = assets;
    this.userAccess = userAccess;
    this.hub = hub;
    this.evidenceService = evidenceService;
    this.flightLogParser = flightLogParser;
    this.flights = flights;
    this.reportAccess = reportAccess;
    this.airspaceMonitor =
        airspaceMonitorProvider != null ? airspaceMonitorProvider.getIfAvailable() : null;
  }

  @Transactional(readOnly = true)
  public boolean canReadFlightData(UUID actorId, UUID inspectionId) {
    return canReadFlightData(requireReadableInspection(actorId, inspectionId), inspectionId);
  }

  @Transactional(readOnly = true)
  public List<FieldSessionFlightResponse> listFlightsForInspection(
      UUID actorId, UUID inspectionId) {
    if (!canReadFlightData(actorId, inspectionId) || flights == null) {
      return List.of();
    }
    return flights
        .findByInspectionIdOrderByFlightDateAscStartedAtAscFlightNumberAsc(inspectionId)
        .stream()
        .map(InspectionDroneHubService::toFlightResponse)
        .toList();
  }

  @Transactional(readOnly = true)
  public List<FieldSessionFlightResponse> listFlightsForSession(
      UUID actorId, UUID inspectionId, UUID sessionId) {
    Scope scope = requireReadableSession(actorId, inspectionId, sessionId);
    if (!canReadFlightData(scope.actor(), inspectionId) || flights == null) {
      return List.of();
    }
    return flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId).stream()
        .map(InspectionDroneHubService::toFlightResponse)
        .toList();
  }

  @Transactional
  public FieldSessionFlightResponse createFlight(
      UUID actorId, UUID inspectionId, UUID sessionId, CreateFieldSessionFlightRequest request) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    requireEditableFlightLogSession(scope);
    if (flights == null) {
      throw failure(
          HttpStatus.SERVICE_UNAVAILABLE,
          "FLIGHTS_UNAVAILABLE",
          "Flight repository is not available.");
    }
    int nextNumber =
        InspectionFieldSessionService.resolveNextFlightNumber(flights, inspectionId, sessionId);
    LocalDate date =
        request != null && request.flightDate() != null
            ? request.flightDate()
            : scope.session().getSessionDate() != null
                ? scope.session().getSessionDate()
                : DemoClock.today();
    String label = request != null ? request.flightLabel() : null;
    FieldSessionFlight created =
        new FieldSessionFlight(sessionId, inspectionId, nextNumber, date, label);
    return toFlightResponse(flights.saveAndFlush(created));
  }

  @Transactional
  public void deleteFlight(UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    requireEditableFlightLogSession(scope);
    if (flights == null) {
      return;
    }
    FieldSessionFlight flight = requireSessionFlight(inspectionId, sessionId, flightId);
    scope.session().removeFlight(flightId);
    flights.delete(flight);
    flights.flush();
    List<FieldSessionFlight> remaining =
        flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId).stream()
            .filter(candidate -> !flightId.equals(candidate.getId()))
            .toList();
    FieldSessionFlight latestReported =
        remaining.stream()
            .filter(FieldSessionFlight::hasPersistedReport)
            .reduce((first, second) -> second)
            .orElse(null);
    scope.session().syncFlightReportFrom(latestReported);
    sessions.saveAndFlush(scope.session());
    clearHubSlotQuietly(inspectionId, flightId);
    if (remaining.isEmpty()) {
      clearHubSlotQuietly(inspectionId, sessionId);
    }
  }

  private void clearHubSlotQuietly(UUID inspectionId, UUID slotId) {
    if (slotId != null) {
      activeHubStreams.remove(slotId);
    }
    if (hub == null || slotId == null) {
      return;
    }
    try {
      hub.clearMission(inspectionId, slotId);
    } catch (RuntimeException ignored) {
      // Deleting persisted flight records must never fail if companion hub cleanup is unreachable.
    }
  }

  @Transactional(readOnly = true)
  public SmartDroneHubPort.Mission start(
      UUID actorId, UUID inspectionId, UUID sessionId, String telemetrySource) {
    return start(actorId, inspectionId, sessionId, telemetrySource, null);
  }

  @Transactional(readOnly = true)
  public SmartDroneHubPort.Mission start(
      UUID actorId, UUID inspectionId, UUID sessionId, String telemetrySource, UUID flightId) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    FlightPermitPolicy.requireApprovedForFlight(scope.inspection(), null, DemoClock.now());
    if (scope.inspection().getStatus() != InspectionStatus.IN_PROGRESS
        || !scope.session().isInProgress()) {
      throw failure(
          HttpStatus.CONFLICT,
          "FIELD_SESSION_NOT_IN_PROGRESS",
          "The field session must be active before connecting SmartDroneHub.");
    }
    if (flightId != null) {
      requireSessionFlight(inspectionId, sessionId, flightId);
    }
    Asset asset =
        assets
            .findByIdAndOwnerCustomerId(
                scope.inspection().getAssetId(), scope.inspection().getOwnerCustomerId())
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection not found."));
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    releaseUnrecordedSiblingSlots(inspectionId, sessionId, hubSlotId);
    SmartDroneHubPort.MissionRequest request =
        new SmartDroneHubPort.MissionRequest(
            inspectionId,
            hubSlotId,
            asset.getName(),
            asset.getLatitude(),
            asset.getLongitude(),
            Inspection.resolveInspectionItems(scope.inspection(), asset.getInspectionItems()),
            normalizeTelemetrySource(telemetrySource));
    SmartDroneHubPort.Mission mission = hub.createMission(request);
    activeHubStreams.put(hubSlotId, new ActiveHubStream(inspectionId, Instant.now()));
    return mission;
  }

  @Transactional(readOnly = true)
  public SmartDroneHubPort.BridgeTicket issueBridgeTicket(
      UUID actorId, UUID inspectionId, UUID sessionId) {
    return issueBridgeTicket(actorId, inspectionId, sessionId, null);
  }

  @Transactional(readOnly = true)
  public SmartDroneHubPort.BridgeTicket issueBridgeTicket(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    FlightPermitPolicy.requireApprovedForFlight(scope.inspection(), null, DemoClock.now());
    if (scope.inspection().getStatus() != InspectionStatus.IN_PROGRESS
        || !scope.session().isInProgress()) {
      throw failure(
          HttpStatus.CONFLICT,
          "FIELD_SESSION_NOT_IN_PROGRESS",
          "The field session must be active before connecting SmartDroneHub.");
    }
    if (flightId != null) {
      requireSessionFlight(inspectionId, sessionId, flightId);
    }
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    releaseUnrecordedSiblingSlots(inspectionId, sessionId, hubSlotId);
    return hub.issueBridgeTicket(actorId, inspectionId, hubSlotId);
  }

  @Transactional
  public SmartDroneHubPort.FlightReport importFlightLog(
      UUID actorId, UUID inspectionId, UUID sessionId, String fileName, InputStream input) {
    return importFlightLog(actorId, inspectionId, sessionId, null, fileName, input, null, null);
  }

  @Transactional
  public SmartDroneHubPort.FlightReport importFlightLog(
      UUID actorId,
      UUID inspectionId,
      UUID sessionId,
      UUID flightId,
      String fileName,
      InputStream input,
      LocalDate flightDate,
      String flightLabel) {
    if (fileName == null || fileName.length() > 255) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "FLIGHT_LOG_FORMAT_UNSUPPORTED",
          "The flight log filename is invalid.");
    }
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    requireEditableFlightLogSession(scope);
    String extension = extension(fileName);
    List<SmartDroneHubPort.FlightTracePoint> trace =
        switch (extension) {
          case "srt" -> flightLogParser.parseSrt(input);
          case "csv" -> flightLogParser.parseCsv(input);
          case "kml" -> flightLogParser.parseKml(input);
          case "gpx" -> flightLogParser.parseGpx(input);
          default ->
              throw failure(
                  HttpStatus.BAD_REQUEST,
                  "FLIGHT_LOG_FORMAT_UNSUPPORTED",
                  "Supported flight log formats are SRT, CSV, KML, and GPX.");
        };
    var timedPoints = trace.stream().filter(point -> point.recordedAt() != null).toList();
    Instant firstTime = timedPoints.size() >= 2 ? timedPoints.getFirst().recordedAt() : null;
    Instant lastTime = timedPoints.size() >= 2 ? timedPoints.getLast().recordedAt() : null;
    Integer duration =
        firstTime != null && lastTime != null
            ? (int) Math.max(0, Duration.between(firstTime, lastTime).getSeconds())
            : null;
    Double distance = trace.size() < 2 ? null : 0d;
    for (int i = 1; i < trace.size(); i++) {
      var prev = trace.get(i - 1);
      var next = trace.get(i);
      distance +=
          haversineMeters(prev.latitude(), prev.longitude(), next.latitude(), next.longitude());
    }
    Double maxAltitude =
        trace.stream()
            .map(SmartDroneHubPort.FlightTracePoint::altitudeMeters)
            .filter(java.util.Objects::nonNull)
            .max(Double::compareTo)
            .orElse(null);
    Integer startBattery =
        trace.stream()
            .map(SmartDroneHubPort.FlightTracePoint::batteryPercent)
            .filter(java.util.Objects::nonNull)
            .findFirst()
            .orElse(null);
    Integer endBattery =
        trace.stream()
            .map(SmartDroneHubPort.FlightTracePoint::batteryPercent)
            .filter(java.util.Objects::nonNull)
            .reduce((a, b) -> b)
            .orElse(null);
    String source = "IMPORTED_LOG_" + extension.toUpperCase(java.util.Locale.ROOT);
    String proximityWarning = "";
    var assetOpt =
        assets.findByIdAndOwnerCustomerId(
            scope.inspection().getAssetId(), scope.inspection().getOwnerCustomerId());
    if (assetOpt.isPresent()) {
      Asset asset = assetOpt.get();
      if (asset.getLatitude() != null && asset.getLongitude() != null) {
        double gapMeters =
            haversineMeters(
                trace.getFirst().latitude(),
                trace.getFirst().longitude(),
                asset.getLatitude().doubleValue(),
                asset.getLongitude().doubleValue());
        if (gapMeters > 5000d) {
          proximityWarning =
              String.format(
                  java.util.Locale.ROOT,
                  " [WARN: First GPS point is %.1f km from registered asset coordinates.]",
                  gapMeters / 1000d);
        }
      }
    }
    String note =
        "Imported flight log: "
            + safeFileName(fileName)
            + ". Flight trace parsed from the uploaded "
            + extension.toUpperCase(java.util.Locale.ROOT)
            + " file; unavailable telemetry fields are not inferred."
            + proximityWarning;
    String serializedTrace = serializeTrace(trace);
    scope
        .session()
        .recordFlightReport(
            source,
            duration,
            distance,
            maxAltitude,
            startBattery,
            endBattery,
            "UNKNOWN",
            note,
            serializedTrace);
    sessions.saveAndFlush(scope.session());
    if (flights != null) {
      FieldSessionFlight target =
          resolveOrCreateFlight(scope.session(), flightId, flightDate, flightLabel);
      target.recordReport(
          source,
          firstTime != null ? firstTime : scope.session().getStartedAt(),
          lastTime != null ? lastTime : scope.session().getEndedAt(),
          duration,
          distance,
          maxAltitude,
          startBattery,
          endBattery,
          "UNKNOWN",
          note,
          serializedTrace);
      flights.saveAndFlush(target);
      if (airspaceMonitor != null) {
        airspaceMonitor.evaluateImportedFlightTrace(inspectionId, sessionId, target.getId(), trace);
      }
      recordFlightAudit(
          actorId,
          target.getId(),
          "FLIGHT_LOG_IMPORTED",
          "RECORDED",
          "inspectionId=" + inspectionId + ",source=" + source);
      return toPersistedFlightReport(scope.session(), target);
    }
    if (airspaceMonitor != null) {
      airspaceMonitor.evaluateImportedFlightTrace(inspectionId, sessionId, null, trace);
    }
    recordFlightAudit(
        actorId,
        scope.session().getId(),
        "FLIGHT_LOG_IMPORTED",
        "RECORDED",
        "inspectionId=" + inspectionId + ",source=" + source);
    return toPersistedFlightReport(scope.session());
  }

  private void recordFlightAudit(
      UUID actorId, UUID entityId, String action, String outcome, String detail) {
    if (auditPort.isPresent() && actorId != null && entityId != null) {
      auditPort
          .get()
          .recordPlatformAction(actorId, "FLIGHT_LOG", entityId, action, outcome, detail);
    }
  }

  @Transactional
  public SmartDroneHubPort.FlightReport declareManualFlight(
      UUID actorId,
      UUID inspectionId,
      UUID sessionId,
      String reasonCode,
      int durationMinutes,
      Double maxAltitudeMeters,
      String notes) {
    return declareManualFlight(
        actorId,
        inspectionId,
        sessionId,
        null,
        reasonCode,
        durationMinutes,
        maxAltitudeMeters,
        notes,
        null,
        null);
  }

  @Transactional
  public SmartDroneHubPort.FlightReport declareManualFlight(
      UUID actorId,
      UUID inspectionId,
      UUID sessionId,
      UUID flightId,
      String reasonCode,
      int durationMinutes,
      Double maxAltitudeMeters,
      String notes,
      LocalDate flightDate,
      String flightLabel) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    requireEditableFlightLogSession(scope);
    if (!List.of("NO_MAVLINK_SUPPORT", "PROPRIETARY_APP", "TELEMETRY_FAILURE")
        .contains(reasonCode)) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "MANUAL_FLIGHT_REASON_INVALID",
          "Choose a supported reason for the manual flight declaration.");
    }
    if (durationMinutes < 1 || durationMinutes > 720 || notes == null || notes.isBlank()) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "MANUAL_FLIGHT_DECLARATION_INVALID",
          "Enter a duration from 1 to 720 minutes and a non-empty field note.");
    }
    if (maxAltitudeMeters != null
        && (!Double.isFinite(maxAltitudeMeters)
            || maxAltitudeMeters < 0
            || maxAltitudeMeters > 10000)) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "MANUAL_FLIGHT_DECLARATION_INVALID",
          "Maximum altitude must be between 0 and 10000 meters.");
    }
    String note =
        "Manual flight declaration (no telemetry). Reason="
            + reasonCode
            + "; estimated duration="
            + durationMinutes
            + " minutes"
            + (maxAltitudeMeters == null
                ? ""
                : "; estimated maximum altitude=" + maxAltitudeMeters + " m")
            + "; Inspector note="
            + notes.trim();
    scope
        .session()
        .recordFlightReport(
            "MANUAL_DECLARATION",
            durationMinutes * 60,
            null,
            maxAltitudeMeters,
            null,
            null,
            "UNKNOWN",
            note,
            "[]");
    sessions.saveAndFlush(scope.session());
    if (flights != null) {
      FieldSessionFlight target =
          resolveOrCreateFlight(scope.session(), flightId, flightDate, flightLabel);
      target.recordReport(
          "MANUAL_DECLARATION",
          null,
          null,
          durationMinutes * 60,
          null,
          maxAltitudeMeters,
          null,
          null,
          "UNKNOWN",
          note,
          "[]");
      if (flightDate != null) {
        target.updateMetadata(flightLabel, flightDate);
      }
      flights.saveAndFlush(target);
      return toPersistedFlightReport(scope.session(), target);
    }
    return toPersistedFlightReport(scope.session());
  }

  @Transactional(readOnly = true)
  public SmartDroneHubPort.Telemetry telemetry(UUID actorId, UUID inspectionId, UUID sessionId) {
    return telemetry(actorId, inspectionId, sessionId, null);
  }

  @Transactional(readOnly = true)
  public SmartDroneHubPort.Telemetry telemetry(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    if (!scope.session().isOpen()) {
      throw failure(
          HttpStatus.CONFLICT,
          "FIELD_SESSION_NOT_IN_PROGRESS",
          "Live telemetry is available only while the Inspector session is active.");
    }
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    SmartDroneHubPort.Telemetry raw;
    try {
      raw = hub.missionTelemetry(inspectionId, hubSlotId);
    } catch (BusinessException exception) {
      if (isMissingHubMission(exception)) {
        return null;
      }
      throw exception;
    }
    if (raw != null
        && !"MISSION_PLANNER_MAVLINK".equals(raw.telemetrySource())
        && raw.connected()
        && !"LANDED".equals(raw.missionState())
        && !"ABORTED".equals(raw.missionState())) {
      activeHubStreams.putIfAbsent(hubSlotId, new ActiveHubStream(inspectionId, Instant.now()));
    }
    return enrichTelemetry(raw);
  }

  @Transactional
  public SmartDroneHubPort.FlightReport completeFlight(
      UUID actorId, UUID inspectionId, UUID sessionId) {
    return completeFlight(actorId, inspectionId, sessionId, null);
  }

  @Transactional
  public SmartDroneHubPort.FlightReport completeFlight(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    FieldSession session = scope.session();
    if (!session.isOpen()) {
      throw failure(
          HttpStatus.CONFLICT,
          "FIELD_SESSION_NOT_IN_PROGRESS",
          "Live telemetry can only be completed while the Inspector session is active.");
    }
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    activeHubStreams.remove(hubSlotId);
    // Live MAVLink telemetry frames are timestamped in real UTC, so never pass a shifted DemoClock
    // instant as endedAt or the computed flight duration jumps by the demo offset.
    return fetchAndPersistHubFlightReport(
        inspectionId, sessionId, flightId, session, Instant.now());
  }

  void capturePendingLiveTelemetry(FieldSession session) {
    if (session == null || session.getId() == null) {
      return;
    }
    UUID inspectionId = session.getInspectionId();
    UUID sessionId = session.getId();
    Instant endedAt = Instant.now();
    boolean capturedAny = false;
    if (flights != null) {
      java.util.List<FieldSessionFlight> sessionFlights =
          flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId);
      if (!sessionFlights.isEmpty()) {
        for (FieldSessionFlight flight : sessionFlights) {
          if (flight.hasPersistedReport()) {
            continue;
          }
          UUID flightId = flight.getId();
          activeHubStreams.remove(flightId);
          if (tryPersistLiveHubReport(session, inspectionId, flightId, flightId, endedAt)) {
            capturedAny = true;
          }
        }
        if (capturedAny) {
          return;
        }
      }
    }
    boolean sessionHasReport =
        session.getTelemetrySource() != null && !"NONE".equals(session.getTelemetrySource());
    if (!sessionHasReport) {
      activeHubStreams.remove(sessionId);
      tryPersistLiveHubReport(session, inspectionId, null, sessionId, endedAt);
    }
  }

  private boolean tryPersistLiveHubReport(
      FieldSession session, UUID inspectionId, UUID flightId, UUID hubSlotId, Instant endedAt) {
    try {
      SmartDroneHubPort.FlightReport report = hub.flightReport(inspectionId, hubSlotId, endedAt);
      if (report == null
          || report.telemetrySource() == null
          || "NONE".equalsIgnoreCase(report.telemetrySource())) {
        return false;
      }
      String sanitizedFinalState = sanitizeFinalState(session, report.finalState());
      persistHubFlightReport(
          session, flightId, report, sanitizedFinalState, report.note(), endedAt);
      clearHubSlotQuietly(inspectionId, hubSlotId);
      return true;
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  /** Aborts one active flight sortie while keeping its parent field session open. */
  @Transactional
  public SmartDroneHubPort.FlightReport abortFlight(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId, String reason) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    FieldSession session = scope.session();
    if (!session.isOpen()) {
      throw failure(
          HttpStatus.CONFLICT,
          "FIELD_SESSION_NOT_IN_PROGRESS",
          "Live telemetry can only be aborted while the Inspector session is active.");
    }
    if (flightId != null && flights != null) {
      requireSessionFlight(inspectionId, sessionId, flightId);
    }
    String trimmedReason = reason == null ? "" : reason.trim();
    if (trimmedReason.isEmpty()) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "FLIGHT_ABORT_REASON_REQUIRED",
          "Enter a reason before aborting this flight.");
    }
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    Instant endedAt = Instant.now();
    activeHubStreams.remove(hubSlotId);

    SmartDroneHubPort.FlightReport hubReport = null;
    try {
      hubReport = hub.flightReport(inspectionId, hubSlotId, endedAt);
    } catch (RuntimeException ignored) {
      // Live telemetry may not have produced frames before the flight was aborted.
    }

    String abortPrefix = "Aborted in flight: " + trimmedReason;
    SmartDroneHubPort.FlightReport reportToPersist;
    String combinedNote;
    if (hubReport != null
        && hubReport.telemetrySource() != null
        && !"NONE".equals(hubReport.telemetrySource())) {
      String existingNote = hubReport.note() != null ? hubReport.note().trim() : "";
      combinedNote = existingNote.isEmpty() ? abortPrefix : abortPrefix + "\n" + existingNote;
      reportToPersist = hubReport;
    } else {
      combinedNote = abortPrefix;
      reportToPersist =
          new SmartDroneHubPort.FlightReport(
              inspectionId,
              hubSlotId,
              "MANUAL_DECLARATION",
              null,
              endedAt,
              0,
              null,
              null,
              null,
              null,
              "ABORTED",
              abortPrefix);
    }

    SmartDroneHubPort.FlightReport persisted =
        persistHubFlightReport(
            session, flightId, reportToPersist, "ABORTED", combinedNote, endedAt);
    clearHubSlotQuietly(inspectionId, hubSlotId);
    recordFlightAudit(
        actorId,
        flightId != null ? flightId : sessionId,
        "FLIGHT_ABORTED",
        "ABORTED",
        "inspectionId=" + inspectionId + ",sessionId=" + sessionId);
    return persisted;
  }

  @Transactional
  public SmartDroneHubPort.FlightReport flightReport(
      UUID actorId, UUID inspectionId, UUID sessionId) {
    return flightReport(actorId, inspectionId, sessionId, null);
  }

  @Transactional
  public SmartDroneHubPort.FlightReport flightReport(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId) {
    Scope scope = requireReadableSession(actorId, inspectionId, sessionId);
    if (!canReadFlightData(scope.actor(), inspectionId)) {
      throw failure(
          HttpStatus.FORBIDDEN,
          "REPORT_NOT_PUBLISHED",
          "Flight data is available after the inspection report is published.");
    }
    FieldSession session = scope.session();
    if (flightId != null && flights != null) {
      FieldSessionFlight flight = requireSessionFlight(inspectionId, sessionId, flightId);
      if (flight.hasPersistedReport()
          && (session.isOpen()
              || (flight.getTelemetrySource() != null
                  && (flight.getTelemetrySource().startsWith("IMPORTED_LOG_")
                      || "MANUAL_DECLARATION".equals(flight.getTelemetrySource())))
              || (flight.getFlightTraceJson() != null
                  && !flight.getFlightTraceJson().isBlank()
                  && !"[]".equals(flight.getFlightTraceJson())))) {
        return toPersistedFlightReport(session, flight);
      }
      if (session.isOpen() && !flight.hasPersistedReport()) {
        throw failure(
            HttpStatus.CONFLICT,
            "FIELD_SESSION_NOT_COMPLETED",
            "Flight report is available after the active field session is completed or aborted.");
      }
      return fetchAndPersistHubFlightReport(
          inspectionId,
          sessionId,
          flightId,
          session,
          flight.getEndedAt() != null ? flight.getEndedAt() : session.getEndedAt());
    }
    if (session.isOpen() && !session.hasPersistedFlightReport()) {
      throw failure(
          HttpStatus.CONFLICT,
          "FIELD_SESSION_NOT_COMPLETED",
          "Flight report is available after the active field session is completed or aborted.");
    }
    if (session.hasPersistedFlightReport()
        && (session.isOpen()
            || session.getTelemetrySource().startsWith("IMPORTED_LOG_")
            || "MANUAL_DECLARATION".equals(session.getTelemetrySource())
            || (session.getFlightTraceJson() != null
                && !session.getFlightTraceJson().isBlank()
                && !"[]".equals(session.getFlightTraceJson())))) {
      return toPersistedFlightReport(session);
    }
    return fetchAndPersistHubFlightReport(
        inspectionId, sessionId, null, session, session.getEndedAt());
  }

  private SmartDroneHubPort.FlightReport fetchAndPersistHubFlightReport(
      UUID inspectionId, UUID sessionId, UUID flightId, FieldSession session, Instant endedAt) {
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    try {
      SmartDroneHubPort.FlightReport report = hub.flightReport(inspectionId, hubSlotId, endedAt);
      String sanitizedFinalState = sanitizeFinalState(session, report.finalState());
      return persistHubFlightReport(
          session, flightId, report, sanitizedFinalState, report.note(), endedAt);
    } catch (RuntimeException ex) {
      Instant started = session.getStartedAt() != null ? session.getStartedAt() : DemoClock.now();
      Instant resolvedEnded = endedAt != null ? endedAt : DemoClock.now();
      int durationSec = (int) Math.max(0L, Duration.between(started, resolvedEnded).getSeconds());
      String finalState =
          FieldSession.ABORTED.equals(session.getStatus()) ? "ABORTED" : "NO_FLIGHT";
      String note = "No MAVLink flight telemetry was recorded for this field session.";
      return new SmartDroneHubPort.FlightReport(
          inspectionId,
          hubSlotId,
          "NONE",
          started,
          resolvedEnded,
          durationSec,
          0.0,
          null,
          null,
          null,
          finalState,
          note,
          java.util.List.of(),
          session.getFlightVideoEvidenceId());
    }
  }

  private SmartDroneHubPort.FlightReport persistHubFlightReport(
      FieldSession session,
      UUID flightId,
      SmartDroneHubPort.FlightReport report,
      String finalState,
      String note,
      Instant fallbackEndedAt) {
    java.util.List<SmartDroneHubPort.FlightTracePoint> trace =
        report.flightTrace() != null ? report.flightTrace() : java.util.List.of();
    String serializedTrace = serializeTrace(trace);
    String serializedDebugLog = serializeDebugLog(report.debugLog());
    Instant traceStart = null;
    Instant traceEnd = null;
    int timestampedPoints = 0;
    for (SmartDroneHubPort.FlightTracePoint point : trace) {
      if (point != null && point.recordedAt() != null) {
        timestampedPoints++;
        if (traceStart == null || point.recordedAt().isBefore(traceStart)) {
          traceStart = point.recordedAt();
        }
        if (traceEnd == null || point.recordedAt().isAfter(traceEnd)) {
          traceEnd = point.recordedAt();
        }
      }
    }
    Instant resolvedStartedAt =
        report.startedAt() != null
            ? report.startedAt()
            : traceStart != null
                ? traceStart
                : "MANUAL_DECLARATION".equals(report.telemetrySource())
                    ? null
                    : session.getStartedAt();
    boolean endedAtDriftedFromTrace =
        timestampedPoints >= 2
            && traceEnd != null
            && (report.endedAt() == null
                || Math.abs(Duration.between(traceEnd, report.endedAt()).getSeconds()) > 3600);
    Instant resolvedEndedAt =
        endedAtDriftedFromTrace
            ? traceEnd
            : report.endedAt() != null ? report.endedAt() : fallbackEndedAt;
    Integer resolvedDurationSeconds = report.durationSeconds();
    if (timestampedPoints >= 2
        && traceStart != null
        && traceEnd != null
        && !traceEnd.isBefore(traceStart)
        && (endedAtDriftedFromTrace
            || resolvedDurationSeconds == null
            || resolvedDurationSeconds < 0)) {
      Instant durationStart =
          resolvedStartedAt != null && !resolvedStartedAt.isAfter(traceEnd)
              ? resolvedStartedAt
              : traceStart;
      resolvedDurationSeconds =
          (int) Math.max(0L, Duration.between(durationStart, traceEnd).getSeconds());
    }
    session.recordFlightReport(
        report.telemetrySource(),
        resolvedDurationSeconds,
        report.distanceFlownMeters(),
        report.maxAltitudeMeters(),
        report.startBatteryPercent(),
        report.endBatteryPercent(),
        finalState,
        note,
        serializedTrace,
        serializedDebugLog);
    sessions.saveAndFlush(session);
    if (flights != null) {
      FieldSessionFlight target = resolveOrCreateFlight(session, flightId, null, null);
      target.recordReport(
          report.telemetrySource(),
          resolvedStartedAt,
          resolvedEndedAt,
          resolvedDurationSeconds,
          report.distanceFlownMeters(),
          report.maxAltitudeMeters(),
          report.startBatteryPercent(),
          report.endBatteryPercent(),
          finalState,
          note,
          serializedTrace,
          serializedDebugLog);
      flights.saveAndFlush(target);
      return toPersistedFlightReport(session, target);
    }
    return toPersistedFlightReport(session);
  }

  @Transactional
  public EvidenceResponse syncFlightVideo(UUID actorId, UUID inspectionId, UUID sessionId) {
    return syncFlightVideo(actorId, inspectionId, sessionId, null, null);
  }

  @Transactional
  public EvidenceResponse syncFlightVideo(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId) {
    return syncFlightVideo(actorId, inspectionId, sessionId, flightId, null);
  }

  @Transactional
  public EvidenceResponse syncFlightVideo(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId, String inspectionItem) {
    Scope scope = requireInspectorSession(actorId, inspectionId, sessionId);
    FieldSession session = scope.session();
    if (evidenceService == null) {
      throw failure(
          HttpStatus.SERVICE_UNAVAILABLE,
          "EVIDENCE_STORAGE_UNAVAILABLE",
          "Evidence service is not available.");
    }
    FieldSessionFlight targetFlight =
        flightId != null && flights != null
            ? requireSessionFlight(inspectionId, sessionId, flightId)
            : null;
    UUID existingVideoId =
        targetFlight != null
            ? targetFlight.getFlightVideoEvidenceId()
            : session.getFlightVideoEvidenceId();
    if (existingVideoId != null) {
      var existing =
          evidenceService.list(actorId, inspectionId).stream()
              .filter(item -> existingVideoId.equals(item.id()) && !item.isDeleted())
              .findFirst();
      if (existing.isPresent()) {
        return existing.get();
      }
    }
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    SmartDroneHubPort.CapturedMedia recording = hub.missionRecording(inspectionId, hubSlotId);
    EvidenceResponse saved =
        inspectionItem == null
            ? evidenceService.storeCapturedMedia(
                actorId,
                inspectionId,
                sessionId,
                recording.fileName(),
                recording.contentType(),
                recording.content(),
                recording.capturedAt(),
                recording.latitude(),
                recording.longitude(),
                recording.locationDescription())
            : evidenceService.storeCapturedMedia(
                actorId,
                inspectionId,
                sessionId,
                recording.fileName(),
                recording.contentType(),
                recording.content(),
                recording.capturedAt(),
                recording.latitude(),
                recording.longitude(),
                recording.locationDescription(),
                null,
                null,
                inspectionItem);
    session.recordFlightVideoEvidenceId(saved.id());
    sessions.saveAndFlush(session);
    if (flights != null) {
      FieldSessionFlight videoTarget =
          targetFlight != null ? targetFlight : resolveOrCreateFlight(session, null, null, null);
      videoTarget.recordVideoEvidenceId(saved.id());
      flights.saveAndFlush(videoTarget);
    }
    return saved;
  }

  @Transactional
  public EvidenceResponse captureSnapshot(UUID actorId, UUID inspectionId, UUID sessionId) {
    return captureSnapshot(actorId, inspectionId, sessionId, null, null);
  }

  @Transactional
  public EvidenceResponse captureSnapshot(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId) {
    return captureSnapshot(actorId, inspectionId, sessionId, flightId, null);
  }

  @Transactional
  public EvidenceResponse captureSnapshot(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID flightId, String inspectionItem) {
    requireInspectorSession(actorId, inspectionId, sessionId);
    if (evidenceService == null) {
      throw failure(
          HttpStatus.SERVICE_UNAVAILABLE,
          "EVIDENCE_STORAGE_UNAVAILABLE",
          "Evidence service is not available.");
    }
    UUID hubSlotId = flightId != null ? flightId : sessionId;
    SmartDroneHubPort.CapturedMedia snapshot = hub.captureSnapshot(inspectionId, hubSlotId);
    return inspectionItem == null
        ? evidenceService.storeCapturedMedia(
            actorId,
            inspectionId,
            sessionId,
            snapshot.fileName(),
            snapshot.contentType(),
            snapshot.content(),
            snapshot.capturedAt(),
            snapshot.latitude(),
            snapshot.longitude(),
            snapshot.locationDescription())
        : evidenceService.storeCapturedMedia(
            actorId,
            inspectionId,
            sessionId,
            snapshot.fileName(),
            snapshot.contentType(),
            snapshot.content(),
            snapshot.capturedAt(),
            snapshot.latitude(),
            snapshot.longitude(),
            snapshot.locationDescription(),
            null,
            null,
            inspectionItem);
  }

  private FieldSessionFlight resolveOrCreateFlight(
      FieldSession session, UUID flightId, LocalDate flightDate, String flightLabel) {
    if (flightId != null) {
      FieldSessionFlight existing =
          requireSessionFlight(session.getInspectionId(), session.getId(), flightId);
      if (flightDate != null || (flightLabel != null && !flightLabel.isBlank())) {
        existing.updateMetadata(flightLabel, flightDate);
      }
      return existing;
    }
    var latestOpt = flights.findTopByFieldSessionIdOrderByFlightNumberDesc(session.getId());
    if (latestOpt.isPresent()) {
      FieldSessionFlight latest = latestOpt.get();
      if (flightDate != null || (flightLabel != null && !flightLabel.isBlank())) {
        latest.updateMetadata(flightLabel, flightDate);
      }
      return latest;
    }
    LocalDate date =
        flightDate != null
            ? flightDate
            : session.getSessionDate() != null ? session.getSessionDate() : DemoClock.today();
    int nextNumber =
        InspectionFieldSessionService.resolveNextFlightNumber(
            flights, session.getInspectionId(), session.getId());
    return flights.saveAndFlush(
        new FieldSessionFlight(
            session.getId(), session.getInspectionId(), nextNumber, date, flightLabel));
  }

  private FieldSessionFlight requireSessionFlight(
      UUID inspectionId, UUID sessionId, UUID flightId) {
    return flights
        .findByIdAndFieldSessionIdAndInspectionId(flightId, sessionId, inspectionId)
        .orElseThrow(
            () ->
                failure(
                    HttpStatus.NOT_FOUND,
                    "FLIGHT_NOT_FOUND",
                    "Flight sortie was not found for this field session."));
  }

  public static FieldSessionFlightResponse toFlightResponse(FieldSessionFlight flight) {
    return new FieldSessionFlightResponse(
        flight.getId(),
        flight.getFieldSessionId(),
        flight.getInspectionId(),
        flight.getFlightNumber(),
        flight.getFlightDate(),
        flight.getFlightLabel(),
        flight.getTelemetrySource(),
        flight.getStartedAt(),
        flight.getEndedAt(),
        flight.getFlightDurationSeconds(),
        flight.getDistanceFlownMeters(),
        flight.getMaxAltitudeMeters(),
        flight.getStartBatteryPercent(),
        flight.getEndBatteryPercent(),
        flight.getFlightFinalState(),
        flight.getFlightReportNote(),
        flight.getFlightVideoEvidenceId(),
        flight.hasPersistedReport(),
        flight.getCreatedAt());
  }

  private static SmartDroneHubPort.FlightReport toPersistedFlightReport(
      FieldSession session, FieldSessionFlight flight) {
    List<SmartDroneHubPort.FlightTracePoint> trace = deserializeTrace(flight.getFlightTraceJson());
    SmartDroneHubPort.FlightDebugLog debugLog = deserializeDebugLog(flight.getDebugLogJson());
    return new SmartDroneHubPort.FlightReport(
        flight.getInspectionId(),
        flight.getId(),
        flight.getTelemetrySource(),
        flight.getStartedAt(),
        flight.getEndedAt(),
        flight.getFlightDurationSeconds(),
        flight.getDistanceFlownMeters() != null
            ? flight.getDistanceFlownMeters().doubleValue()
            : null,
        flight.getMaxAltitudeMeters() != null ? flight.getMaxAltitudeMeters().doubleValue() : null,
        flight.getStartBatteryPercent(),
        flight.getEndBatteryPercent(),
        sanitizeFinalState(session, flight.getFlightFinalState()),
        flight.getFlightReportNote() != null ? flight.getFlightReportNote() : "",
        trace,
        flight.getFlightVideoEvidenceId() != null
            ? flight.getFlightVideoEvidenceId()
            : session.getFlightVideoEvidenceId(),
        debugLog);
  }

  private ActiveUser requireReadableInspection(UUID actorId, UUID inspectionId) {
    ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .orElseThrow(
                () -> failure(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "User not found."));
    boolean isReviewer =
        actor.hasRole(Roles.MANAGER) || actor.hasRole(Roles.ADMIN) || actor.hasRole(Roles.CUSTOMER);
    if (!isReviewer) {
      inspections
          .findAssignedByInspector(inspectionId, actorId)
          .orElseThrow(
              () -> failure(HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection not found."));
      return actor;
    }
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection not found."));
    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw failure(
          HttpStatus.FORBIDDEN,
          "DRONEHUB_SCOPE_DENIED",
          "Access denied to this customer's flight report.");
    }
    return actor;
  }

  private boolean canReadFlightData(ActiveUser actor, UUID inspectionId) {
    return !actor.hasRole(Roles.CUSTOMER)
        || (reportAccess != null && reportAccess.hasPublishedReport(inspectionId));
  }

  private static SmartDroneHubPort.FlightReport toPersistedFlightReport(FieldSession session) {
    List<SmartDroneHubPort.FlightTracePoint> trace = deserializeTrace(session.getFlightTraceJson());
    SmartDroneHubPort.FlightDebugLog debugLog = deserializeDebugLog(session.getDebugLogJson());
    String source = session.getTelemetrySource();
    boolean isImported = source != null && source.startsWith("IMPORTED_LOG_");
    boolean isManual = "MANUAL_DECLARATION".equals(source);
    Instant startedAt = session.getStartedAt();
    Instant endedAt = session.getEndedAt();
    if (isManual) {
      startedAt = null;
      endedAt = null;
    } else if (isImported) {
      var timed =
          trace.stream()
              .map(SmartDroneHubPort.FlightTracePoint::recordedAt)
              .filter(java.util.Objects::nonNull)
              .toList();
      startedAt = timed.size() >= 2 ? timed.getFirst() : null;
      endedAt = timed.size() >= 2 ? timed.getLast() : null;
    }
    return new SmartDroneHubPort.FlightReport(
        session.getInspectionId(),
        session.getId(),
        source,
        startedAt,
        endedAt,
        session.getFlightDurationSeconds(),
        session.getDistanceFlownMeters() != null
            ? session.getDistanceFlownMeters().doubleValue()
            : null,
        session.getMaxAltitudeMeters() != null
            ? session.getMaxAltitudeMeters().doubleValue()
            : null,
        session.getStartBatteryPercent(),
        session.getEndBatteryPercent(),
        sanitizeFinalState(session, session.getFlightFinalState()),
        session.getFlightReportNote() != null ? session.getFlightReportNote() : "",
        trace,
        session.getFlightVideoEvidenceId(),
        debugLog);
  }

  private static String sanitizeFinalState(FieldSession session, String rawFinalState) {
    if (rawFinalState == null || rawFinalState.isBlank()) {
      return "UNKNOWN";
    }
    String normalized = rawFinalState.trim().toUpperCase(java.util.Locale.ROOT);
    if (!session.isOpen()
        && ("IN_FLIGHT".equals(normalized)
            || "ARMED".equals(normalized)
            || "PREFLIGHT".equals(normalized))) {
      return "UNKNOWN";
    }
    return rawFinalState;
  }

  private Scope requireReadableSession(UUID actorId, UUID inspectionId, UUID sessionId) {
    ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .orElseThrow(
                () -> failure(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "User not found."));
    boolean isReviewer =
        actor.hasRole(Roles.MANAGER) || actor.hasRole(Roles.ADMIN) || actor.hasRole(Roles.CUSTOMER);
    if (!isReviewer) {
      return requireInspectorSession(actorId, inspectionId, sessionId);
    }
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection not found."));
    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw failure(
          HttpStatus.FORBIDDEN,
          "DRONEHUB_SCOPE_DENIED",
          "Access denied to this customer's flight report.");
    }
    FieldSession session =
        sessions
            .findByIdAndInspectionId(sessionId, inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "FIELD_SESSION_NOT_FOUND",
                        "Field session not found."));
    return new Scope(inspection, session, actor);
  }

  private static final tools.jackson.databind.ObjectMapper JSON_MAPPER =
      new tools.jackson.databind.ObjectMapper();

  private static String serializeTrace(java.util.List<SmartDroneHubPort.FlightTracePoint> trace) {
    if (trace == null || trace.isEmpty()) {
      return "[]";
    }
    try {
      return JSON_MAPPER.writeValueAsString(trace);
    } catch (RuntimeException ex) {
      throw failure(
          HttpStatus.INTERNAL_SERVER_ERROR,
          "FLIGHT_TRACE_SERIALIZATION_FAILED",
          "The flight trace could not be saved.");
    }
  }

  private static java.util.List<SmartDroneHubPort.FlightTracePoint> deserializeTrace(String json) {
    if (json == null || json.isBlank()) {
      return java.util.List.of();
    }
    try {
      return JSON_MAPPER.readValue(
          json,
          JSON_MAPPER
              .getTypeFactory()
              .constructCollectionType(
                  java.util.List.class, SmartDroneHubPort.FlightTracePoint.class));
    } catch (RuntimeException ex) {
      return java.util.List.of();
    }
  }

  private static String serializeDebugLog(SmartDroneHubPort.FlightDebugLog debugLog) {
    if (debugLog == null) {
      return null;
    }
    try {
      return JSON_MAPPER.writeValueAsString(debugLog);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static SmartDroneHubPort.FlightDebugLog deserializeDebugLog(String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return JSON_MAPPER.readValue(json, SmartDroneHubPort.FlightDebugLog.class);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private Scope requireInspectorSession(UUID actorId, UUID inspectionId, UUID sessionId) {
    ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .filter(user -> user.hasRole(Roles.INSPECTOR))
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.FORBIDDEN,
                        "DRONEHUB_SCOPE_DENIED",
                        "Only the assigned active Inspector may access mission telemetry."));
    Inspection inspection =
        inspections
            .findAssignedByInspector(inspectionId, actorId)
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection not found."));
    FieldSession session =
        sessions
            .findByIdAndInspectionId(sessionId, inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "FIELD_SESSION_NOT_FOUND",
                        "Field session not found."));
    return new Scope(inspection, session, actor);
  }

  private static String normalizeTelemetrySource(String telemetrySource) {
    if (telemetrySource == null || telemetrySource.isBlank()) {
      return "AUTO";
    }
    String normalized = telemetrySource.trim().toUpperCase(java.util.Locale.ROOT);
    if (!normalized.equals("AUTO")
        && !normalized.equals("MAVLINK")
        && !normalized.equals("SIMULATION")) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "DRONEHUB_SOURCE_INVALID",
          "Telemetry source must be AUTO, MAVLINK, or SIMULATION.");
    }
    return normalized;
  }

  /**
   * Allows uploading or replacing a fallback flight log while the session is active, or while the
   * completed inspection is still in FIELD_COMPLETED before report submission for review.
   */
  private static void requireEditableFlightLogSession(Scope scope) {
    boolean isActive =
        scope.inspection().getStatus() == InspectionStatus.IN_PROGRESS
            && scope.session().isInProgress();
    boolean isPreSubmissionCompleted =
        scope.inspection().getStatus() == InspectionStatus.FIELD_COMPLETED
            && FieldSession.FIELD_COMPLETED.equals(scope.session().getStatus())
            && scope.inspection().isFlightPermitApproved();
    if (!isActive && !isPreSubmissionCompleted) {
      if (scope.inspection().getStatus() == InspectionStatus.IN_PROGRESS
          || scope.session().isInProgress()) {
        FlightPermitPolicy.requireApprovedForFlight(scope.inspection(), null, DemoClock.now());
      }
      throw failure(
          HttpStatus.CONFLICT,
          "FIELD_SESSION_NOT_IN_PROGRESS",
          "Flight logs can only be uploaded while the session is active or before the inspection is submitted for review.");
    }
    if (isActive) {
      FlightPermitPolicy.requireApprovedForFlight(scope.inspection(), null, DemoClock.now());
    }
  }

  private static String extension(String fileName) {
    if (fileName == null) return "";
    int dot = fileName.lastIndexOf('.');
    return dot < 0 ? "" : fileName.substring(dot + 1).trim().toLowerCase(java.util.Locale.ROOT);
  }

  private static String safeFileName(String fileName) {
    if (fileName == null || fileName.isBlank()) return "uploaded log";
    String sanitized = fileName.replaceAll("[\\r\\n]", "").replaceAll("[/\\\\]", "_");
    return sanitized.substring(0, Math.min(120, sanitized.length()));
  }

  private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double earth = 6_371_000d;
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2)
                * Math.sin(dLon / 2);
    return 2 * earth * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  }

  private void releaseUnrecordedSiblingSlots(UUID inspectionId, UUID sessionId, UUID hubSlotId) {
    if (flights == null || hub == null || sessionId == null) {
      return;
    }
    for (FieldSessionFlight sibling :
        flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId)) {
      if (sibling.getId() != null
          && !sibling.getId().equals(hubSlotId)
          && !sibling.hasPersistedReport()) {
        clearHubSlotQuietly(inspectionId, sibling.getId());
      }
    }
  }

  private static boolean isMissingHubMission(BusinessException exception) {
    return HttpStatus.BAD_GATEWAY.equals(exception.status())
        && exception.getMessage() != null
        && exception.getMessage().contains("HTTP 404");
  }

  private static BusinessException failure(HttpStatus status, String code, String detail) {
    return new BusinessException(status, code, detail);
  }

  @Scheduled(fixedDelay = 1000)
  void relayActiveLegacyStreams() {
    if (activeHubStreams.isEmpty() || hub == null || airspaceMonitor == null) {
      return;
    }
    Instant cutoff = Instant.now().minus(Duration.ofMinutes(30));
    activeHubStreams.forEach(
        (slotId, stream) -> {
          if (stream.startedAt().isBefore(cutoff)) {
            activeHubStreams.remove(slotId);
            return;
          }
          try {
            SmartDroneHubPort.Telemetry telemetry =
                hub.missionTelemetry(stream.inspectionId(), slotId);
            if (telemetry == null) {
              return;
            }
            if ("MISSION_PLANNER_MAVLINK".equals(telemetry.telemetrySource())) {
              // Remote WebSocket sessions already push directly via
              // TelemetryIngestWebSocketHandler.
              activeHubStreams.remove(slotId);
              return;
            }
            airspaceMonitor.onLiveTelemetry(telemetry);
            if ("LANDED".equals(telemetry.missionState())
                || "ABORTED".equals(telemetry.missionState())) {
              activeHubStreams.remove(slotId);
            }
          } catch (RuntimeException ex) {
            activeHubStreams.remove(slotId);
          }
        });
  }

  private SmartDroneHubPort.Telemetry enrichTelemetry(SmartDroneHubPort.Telemetry raw) {
    if (raw == null) {
      return null;
    }
    int bufferMeters =
        airspaceMonitor != null
            ? airspaceMonitor.resolveProximityBufferMeters()
            : (operationsPolicy != null
                ? operationsPolicy.getGeofenceProximityBufferMeters()
                : PlatformOperationsPolicyPort.DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS);
    AirspaceZoneAdvisor.AirspaceProximityAssessment assessment = raw.airspaceProximity();
    if (assessment == null
        && raw.latitude() != null
        && raw.longitude() != null
        && airspaceAdvisor != null) {
      assessment =
          airspaceAdvisor.evaluateTelemetryPoint(raw.latitude(), raw.longitude(), bufferMeters);
    }
    if (assessment == raw.airspaceProximity()
        && java.util.Objects.equals(raw.geofenceProximityBufferMeters(), bufferMeters)) {
      return raw;
    }
    SmartDroneHubPort.Telemetry enriched = raw.withAirspaceContext(assessment, bufferMeters);
    return enriched != null ? enriched : raw;
  }

  private record ActiveHubStream(UUID inspectionId, Instant startedAt) {}

  private record Scope(Inspection inspection, FieldSession session, ActiveUser actor) {}
}
