package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.inspections.api.dto.response.FlightAirspaceViolationResponse;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.FieldSessionFlight;
import com.smartdroneinspection.inspections.domain.FlightAirspaceViolation;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.events.AirspaceProximityAlertEvent;
import com.smartdroneinspection.inspections.events.TelemetryUpdatedEvent;
import com.smartdroneinspection.inspections.repository.FieldSessionFlightRepository;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.FlightAirspaceViolationRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.inspections.spi.TelemetryFrameObserver;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import com.smartdroneinspection.shared.api.PlatformAuditPort;
import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Monitors live MAVLink telemetry and imported flight traces against no-fly/restricted polygon
 * boundaries and emits configurable proximity (default 50 m) and breach alerts.
 */
@Service
public class FlightAirspaceMonitorService implements TelemetryFrameObserver {

  public static final double PROXIMITY_BUFFER_METERS = 50.0;
  private static final Duration ALERT_COOLDOWN = Duration.ofSeconds(15);

  private record ActiveZoneState(String zoneCode, String severity) {}

  private final AirspaceZoneAdvisor airspaceAdvisor;
  private final FlightAirspaceViolationRepository violationRepository;
  private final InspectionRepository inspections;
  private final FieldSessionRepository sessions;
  private final UserAccess userAccess;
  private final PlatformAuditPort auditPort;
  private final ApplicationEventPublisher eventPublisher;
  private final ConcurrentHashMap<String, Instant> cooldownByKey = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, ActiveZoneState> activeStateByScope =
      new ConcurrentHashMap<>();
  private FieldSessionFlightRepository flights;
  private PlatformOperationsPolicyPort operationsPolicy;

  public FlightAirspaceMonitorService(
      AirspaceZoneAdvisor airspaceAdvisor,
      FlightAirspaceViolationRepository violationRepository,
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      UserAccess userAccess,
      PlatformAuditPort auditPort,
      ApplicationEventPublisher eventPublisher) {
    this.airspaceAdvisor = airspaceAdvisor;
    this.violationRepository = violationRepository;
    this.inspections = inspections;
    this.sessions = sessions;
    this.userAccess = userAccess;
    this.auditPort = auditPort;
    this.eventPublisher = eventPublisher;
  }

  @Autowired
  void setOptionalPorts(
      ObjectProvider<FieldSessionFlightRepository> flightsProvider,
      ObjectProvider<PlatformOperationsPolicyPort> operationsPolicyProvider) {
    this.flights = flightsProvider != null ? flightsProvider.getIfAvailable() : null;
    this.operationsPolicy =
        operationsPolicyProvider != null ? operationsPolicyProvider.getIfAvailable() : null;
  }

  public int resolveProximityBufferMeters() {
    return operationsPolicy != null
        ? operationsPolicy.getGeofenceProximityBufferMeters()
        : PlatformOperationsPolicyPort.DEFAULT_GEOFENCE_PROXIMITY_BUFFER_METERS;
  }

  @Override
  public void onLiveTelemetry(SmartDroneHubPort.Telemetry telemetry) {
    if (telemetry == null || telemetry.inspectionId() == null) {
      return;
    }
    int bufferMeters = resolveProximityBufferMeters();
    ResolvedSlot slot =
        resolveSessionAndFlight(telemetry.inspectionId(), telemetry.fieldSessionId());
    Instant observedAt =
        telemetry.lastUpdateAt() != null ? telemetry.lastUpdateAt() : Instant.now();

    AirspaceZoneAdvisor.AirspaceProximityAssessment assessment = null;
    if (hasValidGps(telemetry.latitude(), telemetry.longitude())
        && airspaceAdvisor != null
        && slot.sessionId() != null) {
      assessment =
          airspaceAdvisor.evaluateTelemetryPoint(
              telemetry.latitude(), telemetry.longitude(), bufferMeters);
      recordAssessmentIfNeeded(
          telemetry.inspectionId(),
          slot.sessionId(),
          slot.flightId(),
          telemetry.latitude(),
          telemetry.longitude(),
          telemetry.altitudeMeters(),
          "LIVE_TELEMETRY",
          observedAt,
          assessment,
          cooldownByKey,
          activeStateByScope);
    } else if (hasValidGps(telemetry.latitude(), telemetry.longitude())
        && airspaceAdvisor != null) {
      assessment =
          airspaceAdvisor.evaluateTelemetryPoint(
              telemetry.latitude(), telemetry.longitude(), bufferMeters);
    }

    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new TelemetryUpdatedEvent(
              telemetry.inspectionId(),
              slot.sessionId() != null ? slot.sessionId() : telemetry.fieldSessionId(),
              slot.flightId(),
              telemetry.missionState(),
              telemetry.telemetrySource(),
              telemetry.connected(),
              telemetry.signalState(),
              observedAt,
              telemetry.latitude(),
              telemetry.longitude(),
              telemetry.altitudeMeters(),
              telemetry.groundSpeedMps(),
              telemetry.headingDeg(),
              telemetry.batteryPercent(),
              telemetry.gpsFixType(),
              telemetry.satellitesVisible(),
              telemetry.flightMode(),
              telemetry.armed(),
              telemetry.currentWaypoint(),
              telemetry.distanceFlownMeters(),
              assessment,
              bufferMeters));
    }
  }

  @Override
  @Transactional
  public void onTelemetryFrame(
      UUID inspectionId,
      UUID fieldSessionId,
      BigDecimal latitude,
      BigDecimal longitude,
      Double altitudeMeters,
      Instant observedAt) {
    if (inspectionId == null || fieldSessionId == null || latitude == null || longitude == null) {
      return;
    }
    ResolvedSlot slot = resolveSessionAndFlight(inspectionId, fieldSessionId);
    if (slot.sessionId() == null) {
      return;
    }
    Instant timestamp = observedAt != null ? observedAt : Instant.now();
    evaluateSinglePoint(
        inspectionId,
        slot.sessionId(),
        slot.flightId(),
        latitude,
        longitude,
        altitudeMeters,
        "LIVE_TELEMETRY",
        timestamp,
        cooldownByKey,
        activeStateByScope);
  }

  @Transactional
  public List<FlightAirspaceViolationResponse> evaluateImportedFlightTrace(
      UUID inspectionId,
      UUID fieldSessionId,
      UUID flightId,
      List<SmartDroneHubPort.FlightTracePoint> trace) {
    if (inspectionId == null
        || fieldSessionId == null
        || trace == null
        || trace.isEmpty()
        || airspaceAdvisor == null) {
      return List.of();
    }
    List<FlightAirspaceViolationResponse> recorded = new ArrayList<>();
    Map<String, Instant> batchCooldown = new HashMap<>();
    Map<String, ActiveZoneState> batchState = new HashMap<>();
    for (int i = 0; i < trace.size(); i++) {
      SmartDroneHubPort.FlightTracePoint point = trace.get(i);
      Instant pointTime =
          point.recordedAt() != null ? point.recordedAt() : Instant.now().plusSeconds(i);
      FlightAirspaceViolationResponse saved =
          evaluateSinglePoint(
              inspectionId,
              fieldSessionId,
              flightId,
              BigDecimal.valueOf(point.latitude()).setScale(6, RoundingMode.HALF_UP),
              BigDecimal.valueOf(point.longitude()).setScale(6, RoundingMode.HALF_UP),
              point.altitudeMeters(),
              "IMPORTED_LOG",
              pointTime,
              batchCooldown,
              batchState);
      if (saved != null) {
        recorded.add(saved);
      }
    }
    return List.copyOf(recorded);
  }

  @Transactional(readOnly = true)
  public List<FlightAirspaceViolationResponse> listViolations(
      UUID actorId, UUID inspectionId, UUID sessionId) {
    requireAuthorizedSessionReader(actorId, inspectionId, sessionId);
    return violationRepository.findByFieldSessionIdOrderByDetectedAtDesc(sessionId).stream()
        .map(FlightAirspaceViolationResponse::from)
        .toList();
  }

  @Transactional
  public FlightAirspaceViolationResponse acknowledgeViolation(
      UUID actorId, UUID inspectionId, UUID sessionId, UUID violationId) {
    UserAccess.ActiveUser actor = requireAuthorizedSessionReader(actorId, inspectionId, sessionId);
    FlightAirspaceViolation violation =
        violationRepository
            .findById(violationId)
            .filter(v -> v.getFieldSessionId().equals(sessionId))
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Airspace alert was not found"));
    if (violation.getAcknowledgedAt() == null) {
      violation.acknowledge(actor.id());
      violation = violationRepository.saveAndFlush(violation);
    }
    return FlightAirspaceViolationResponse.from(violation);
  }

  private FlightAirspaceViolationResponse evaluateSinglePoint(
      UUID inspectionId,
      UUID fieldSessionId,
      UUID flightId,
      BigDecimal latitude,
      BigDecimal longitude,
      Double altitudeMeters,
      String detectionSource,
      Instant observedAt,
      Map<String, Instant> throttleMap,
      Map<String, ActiveZoneState> activeStateMap) {
    if (airspaceAdvisor == null || !hasValidGps(latitude, longitude)) {
      return null;
    }
    AirspaceZoneAdvisor.AirspaceProximityAssessment assessment =
        airspaceAdvisor.evaluateTelemetryPoint(latitude, longitude, resolveProximityBufferMeters());
    return recordAssessmentIfNeeded(
        inspectionId,
        fieldSessionId,
        flightId,
        latitude,
        longitude,
        altitudeMeters,
        detectionSource,
        observedAt,
        assessment,
        throttleMap,
        activeStateMap);
  }

  private FlightAirspaceViolationResponse recordAssessmentIfNeeded(
      UUID inspectionId,
      UUID fieldSessionId,
      UUID flightId,
      BigDecimal latitude,
      BigDecimal longitude,
      Double altitudeMeters,
      String detectionSource,
      Instant observedAt,
      AirspaceZoneAdvisor.AirspaceProximityAssessment assessment,
      Map<String, Instant> throttleMap,
      Map<String, ActiveZoneState> activeStateMap) {
    String scopeKey = scopeKey(fieldSessionId, flightId);
    String severity = resolveSeverity(assessment);
    if (severity == null || assessment.zoneCode() == null) {
      activeStateMap.remove(scopeKey);
      return null;
    }

    ActiveZoneState nextState = new ActiveZoneState(assessment.zoneCode(), severity);
    ActiveZoneState prevState = activeStateMap.get(scopeKey);
    String cooldownKey = scopeKey + ":" + assessment.zoneCode() + ":" + severity;

    if (nextState.equals(prevState)) {
      throttleMap.put(cooldownKey, observedAt);
      return null;
    }

    if (prevState != null
        && prevState.zoneCode().equals(assessment.zoneCode())
        && "NO_FLY_BREACH".equals(prevState.severity())
        && "PROXIMITY_50M".equals(severity)) {
      activeStateMap.put(scopeKey, nextState);
      throttleMap.put(cooldownKey, observedAt);
      return null;
    }

    Instant prev = throttleMap.get(cooldownKey);
    if (prev != null && prev.plus(ALERT_COOLDOWN).isAfter(observedAt)) {
      activeStateMap.put(scopeKey, nextState);
      throttleMap.put(cooldownKey, observedAt);
      return null;
    }

    Inspection inspection = inspections.findById(inspectionId).orElse(null);
    FieldSession session =
        sessions.findByIdAndInspectionId(fieldSessionId, inspectionId).orElse(null);
    if (inspection == null || session == null || inspection.getInspectorId() == null) {
      return null;
    }

    activeStateMap.put(scopeKey, nextState);
    throttleMap.put(cooldownKey, observedAt);
    if ("NO_FLY_BREACH".equals(severity)) {
      throttleMap.put(scopeKey + ":" + assessment.zoneCode() + ":PROXIMITY_50M", observedAt);
    }
    BigDecimal distanceDecimal =
        assessment.distanceToNearestNoFlyMeters() != null
            ? BigDecimal.valueOf(assessment.distanceToNearestNoFlyMeters())
                .setScale(2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    BigDecimal altDecimal =
        altitudeMeters != null && Double.isFinite(altitudeMeters)
            ? BigDecimal.valueOf(altitudeMeters).setScale(2, RoundingMode.HALF_UP)
            : null;

    FlightAirspaceViolation saved =
        violationRepository.saveAndFlush(
            new FlightAirspaceViolation(
                inspectionId,
                fieldSessionId,
                flightId,
                inspection.getInspectorId(),
                inspection.getDroneId(),
                assessment.zoneCode(),
                assessment.zoneName() != null ? assessment.zoneName() : assessment.zoneCode(),
                assessment.zoneType() != null ? assessment.zoneType() : "NO_FLY_ZONE",
                severity,
                distanceDecimal,
                latitude,
                longitude,
                altDecimal,
                detectionSource,
                observedAt));

    if (auditPort != null) {
      String outcome = "NO_FLY_BREACH".equals(severity) ? "BREACH" : "WARNING";
      String detail =
          severity
              + " zone="
              + saved.getZoneCode()
              + " distanceM="
              + saved.getDistanceToZoneMeters()
              + " source="
              + detectionSource;
      auditPort.recordPlatformAction(
          inspection.getInspectorId(),
          "FIELD_SESSION",
          fieldSessionId,
          "AIRSPACE_GEOFENCE_ALERT",
          outcome,
          detail);
    }

    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new AirspaceProximityAlertEvent(
              saved.getId(),
              inspectionId,
              fieldSessionId,
              inspection.getOwnerCustomerId(),
              inspection.getInspectorId(),
              inspection.getDroneId(),
              saved.getZoneCode(),
              saved.getZoneName(),
              saved.getZoneType(),
              saved.getViolationSeverity(),
              saved.getDistanceToZoneMeters(),
              saved.getLatitude(),
              saved.getLongitude(),
              altitudeMeters,
              detectionSource,
              saved.getDetectedAt()));
    }

    return FlightAirspaceViolationResponse.from(saved);
  }

  private static String scopeKey(UUID fieldSessionId, UUID flightId) {
    return flightId != null ? fieldSessionId + ":" + flightId : fieldSessionId.toString();
  }

  private static boolean hasValidGps(BigDecimal latitude, BigDecimal longitude) {
    return latitude != null
        && longitude != null
        && !(latitude.abs().doubleValue() < 1e-6 && longitude.abs().doubleValue() < 1e-6);
  }

  private static String resolveSeverity(
      AirspaceZoneAdvisor.AirspaceProximityAssessment assessment) {
    if (assessment == null) {
      return null;
    }
    if (assessment.insideNoFlyZone()) {
      return "NO_FLY_BREACH";
    }
    if (assessment.withinBuffer()) {
      return "PROXIMITY_50M";
    }
    if (assessment.insideRestrictedZone()) {
      return "RESTRICTED_ENTRY";
    }
    return null;
  }

  private UserAccess.ActiveUser requireAuthorizedSessionReader(
      UUID actorId, UUID inspectionId, UUID sessionId) {
    UserAccess.ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .orElseThrow(
                () ->
                    new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not active"));
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
    sessions
        .findByIdAndInspectionId(sessionId, inspectionId)
        .orElseThrow(
            () ->
                new BusinessException(
                    HttpStatus.NOT_FOUND, "NOT_FOUND", "Field session not found"));
    boolean isAdminOrManager = actor.hasRole(Roles.ADMIN) || actor.hasRole(Roles.MANAGER);
    boolean isAssignedInspector =
        actor.hasRole(Roles.INSPECTOR) && actor.id().equals(inspection.getInspectorId());
    if (!isAdminOrManager && !isAssignedInspector) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "You do not have permission to view airspace alerts for this session");
    }
    return actor;
  }

  private record ResolvedSlot(UUID sessionId, UUID flightId) {}

  private ResolvedSlot resolveSessionAndFlight(UUID inspectionId, UUID hubSlotId) {
    if (hubSlotId == null) {
      return new ResolvedSlot(null, null);
    }
    if (flights != null) {
      FieldSessionFlight flight = flights.findById(hubSlotId).orElse(null);
      if (flight != null && inspectionId.equals(flight.getInspectionId())) {
        return new ResolvedSlot(flight.getFieldSessionId(), flight.getId());
      }
    }
    return new ResolvedSlot(hubSlotId, null);
  }
}
