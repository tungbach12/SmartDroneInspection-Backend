package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.enums.DroneServiceability;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.inspections.api.dto.FieldSessionChecklistDto.ChecklistItemSnapshot;
import com.smartdroneinspection.inspections.api.dto.FieldSessionChecklistDto.PreFlightConditions;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.FieldSessionFlight;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.InspectionReport;
import com.smartdroneinspection.inspections.domain.InspectorReliabilityEvent;
import com.smartdroneinspection.inspections.domain.InspectorReliabilityEvent.EventType;
import com.smartdroneinspection.inspections.domain.enums.AssignmentStatus;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.domain.enums.ReportStatus;
import com.smartdroneinspection.inspections.events.FieldSessionAbortedEvent;
import com.smartdroneinspection.inspections.events.FieldSessionCompletedEvent;
import com.smartdroneinspection.inspections.events.FieldSessionForceAbortedEvent;
import com.smartdroneinspection.inspections.reportcontext.ReportContextAccess;
import com.smartdroneinspection.inspections.repository.FieldSessionFlightRepository;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionReportRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.repository.InspectorReliabilityEventRepository;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.api.PlatformAuditPort;
import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InspectionFieldSessionService {

  private final InspectionRepository inspections;
  private final FieldSessionRepository sessions;
  private final UserAccess userAccess;
  private final EntityManager entityManager;
  private final ObjectProvider<ReportContextAccess> reportContextAccessProvider;
  private final ApplicationEventPublisher eventPublisher;
  private final ObjectProvider<DroneRepository> dronesProvider;
  private final ObjectProvider<InspectorReliabilityEventRepository> reliabilityEventsProvider;
  private final ObjectProvider<FieldSessionFlightRepository> flightsProvider;
  private final ObjectProvider<InspectionReportRepository> reportsProvider;
  private Optional<PlatformAuditPort> auditPort = Optional.empty();
  private ObjectProvider<InspectionDroneHubService> droneHubServiceProvider;
  private ObjectProvider<PlatformOperationsPolicyPort> operationsPolicyProvider;

  @Autowired
  void setAuditPort(Optional<PlatformAuditPort> auditPort) {
    this.auditPort = auditPort != null ? auditPort : Optional.empty();
  }

  @Autowired
  void setDroneHubServiceProvider(
      ObjectProvider<InspectionDroneHubService> droneHubServiceProvider) {
    this.droneHubServiceProvider = droneHubServiceProvider;
  }

  @Autowired
  void setOperationsPolicyProvider(
      ObjectProvider<PlatformOperationsPolicyPort> operationsPolicyProvider) {
    this.operationsPolicyProvider = operationsPolicyProvider;
  }

  private boolean isBlockEarlyInspectionStartEnabled() {
    PlatformOperationsPolicyPort policy =
        operationsPolicyProvider != null ? operationsPolicyProvider.getIfAvailable() : null;
    return policy != null && policy.isBlockEarlyInspectionStart();
  }

  private static final String SESSION_SCOPE_DENIED = "SESSION_SCOPE_DENIED";
  private static final String SESSION_NOT_FOUND = "SESSION_NOT_FOUND";
  private static final String SESSION_NOT_IN_PROGRESS = "SESSION_NOT_IN_PROGRESS";
  private static final String FIELD_SESSION_NOT_FOUND = "Field session was not found.";

  public InspectionFieldSessionService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      UserAccess userAccess,
      EntityManager entityManager) {
    this(inspections, sessions, userAccess, entityManager, null, null, null, null, null, null);
  }

  public InspectionFieldSessionService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      UserAccess userAccess,
      EntityManager entityManager,
      ObjectProvider<ReportContextAccess> reportContextAccessProvider,
      ApplicationEventPublisher eventPublisher) {
    this(
        inspections,
        sessions,
        userAccess,
        entityManager,
        reportContextAccessProvider,
        eventPublisher,
        null,
        null,
        null,
        null);
  }

  public InspectionFieldSessionService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      UserAccess userAccess,
      EntityManager entityManager,
      ObjectProvider<ReportContextAccess> reportContextAccessProvider,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<DroneRepository> dronesProvider) {
    this(
        inspections,
        sessions,
        userAccess,
        entityManager,
        reportContextAccessProvider,
        eventPublisher,
        dronesProvider,
        null,
        null,
        null);
  }

  public InspectionFieldSessionService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      UserAccess userAccess,
      EntityManager entityManager,
      ObjectProvider<ReportContextAccess> reportContextAccessProvider,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<DroneRepository> dronesProvider,
      ObjectProvider<InspectorReliabilityEventRepository> reliabilityEventsProvider) {
    this(
        inspections,
        sessions,
        userAccess,
        entityManager,
        reportContextAccessProvider,
        eventPublisher,
        dronesProvider,
        reliabilityEventsProvider,
        null,
        null);
  }

  public InspectionFieldSessionService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      UserAccess userAccess,
      EntityManager entityManager,
      ObjectProvider<ReportContextAccess> reportContextAccessProvider,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<DroneRepository> dronesProvider,
      ObjectProvider<InspectorReliabilityEventRepository> reliabilityEventsProvider,
      ObjectProvider<FieldSessionFlightRepository> flightsProvider) {
    this(
        inspections,
        sessions,
        userAccess,
        entityManager,
        reportContextAccessProvider,
        eventPublisher,
        dronesProvider,
        reliabilityEventsProvider,
        flightsProvider,
        null);
  }

  @Autowired
  public InspectionFieldSessionService(
      InspectionRepository inspections,
      FieldSessionRepository sessions,
      UserAccess userAccess,
      EntityManager entityManager,
      ObjectProvider<ReportContextAccess> reportContextAccessProvider,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<DroneRepository> dronesProvider,
      ObjectProvider<InspectorReliabilityEventRepository> reliabilityEventsProvider,
      ObjectProvider<FieldSessionFlightRepository> flightsProvider,
      ObjectProvider<InspectionReportRepository> reportsProvider) {
    this.inspections = inspections;
    this.sessions = sessions;
    this.userAccess = userAccess;
    this.entityManager = entityManager;
    this.reportContextAccessProvider = reportContextAccessProvider;
    this.eventPublisher = eventPublisher;
    this.dronesProvider = dronesProvider;
    this.reliabilityEventsProvider = reliabilityEventsProvider;
    this.flightsProvider = flightsProvider;
    this.reportsProvider = reportsProvider;
  }

  @Transactional
  public FieldSession start(UUID inspectorId, UUID inspectionId, String preFlightChecklistNote) {
    return start(inspectorId, inspectionId, preFlightChecklistNote, false, null, null, null);
  }

  @Transactional
  public FieldSession start(
      UUID inspectorId, UUID inspectionId, String preFlightChecklistNote, boolean startNow) {
    return start(inspectorId, inspectionId, preFlightChecklistNote, startNow, null, null, null);
  }

  @Transactional
  public FieldSession start(
      UUID inspectorId,
      UUID inspectionId,
      String preFlightChecklistNote,
      boolean startNow,
      LocalDate sessionDate,
      List<ChecklistItemSnapshot> preFlightChecklistSnapshot,
      PreFlightConditions preFlightConditions) {
    requireInspector(inspectorId);
    if (preFlightChecklistNote == null || preFlightChecklistNote.isBlank()) {
      throw sessionFailure(
          "PREFLIGHT_CHECKLIST_REQUIRED",
          "Record the completed pre-flight checklist before starting the session.");
    }

    Inspection inspection = lockInspection(inspectionId, inspectorId);
    if (!inspection.isInspectedBy(inspectorId)) {
      throw sessionFailure(SESSION_SCOPE_DENIED, "This inspection is not assigned to you.");
    }
    if (inspection.isReassignmentRequired()
        || inspection.getAssignmentStatus() == AssignmentStatus.DECLINED) {
      throw sessionFailure(
          "REASSIGNMENT_REQUIRED",
          "This inspection was declined and is awaiting manager reassignment or rescheduling.");
    }
    if (inspection.getAssignmentStatus() == AssignmentStatus.PENDING_ACCEPTANCE) {
      throw sessionFailure(
          "ASSIGNMENT_NOT_ACCEPTED",
          "You must accept this mission assignment before starting the field session.");
    }
    Instant checkAt = DemoClock.now();
    if (inspection.getPlannedEndAt() != null && checkAt.isAfter(inspection.getPlannedEndAt())) {
      throw sessionFailure(
          "SCHEDULE_WINDOW_EXPIRED",
          "Cannot start field work after the scheduled window has elapsed; ask a manager to reschedule.");
    }
    UserAccess.ActiveUser inspector =
        userAccess
            .findActiveUser(inspectorId)
            .orElseThrow(
                () ->
                    sessionFailure("INSPECTOR_NOT_FOUND", "The assigned Inspector is not active."));
    if (!inspector.hasValidPilotLicense(checkAt)) {
      throw sessionFailure(
          "PILOT_LICENSE_INVALID",
          "Cannot start field work without a current pilot license number, expiry, and uploaded scan.");
    }
    requireNoOpenSession(inspectionId);
    userAccess
        .findActiveUser(inspectorId)
        .filter(
            actor ->
                actor.pilotLicenseExpiresAt() != null
                    && !actor.pilotLicenseExpiresAt().isAfter(checkAt))
        .ifPresent(
            actor -> {
              throw sessionFailure(
                  "PILOT_LICENSE_EXPIRED",
                  "Your UAV pilot license has expired. Renew and update your license before starting a flight session.");
            });
    if (startNow
        && (inspection.getStatus() == InspectionStatus.SCHEDULED
            || inspection.getStatus() == InspectionStatus.FIELD_COMPLETED)
        && inspection.isFlightPermitApproved()
        && (inspection.getFlightPermitValidTo() == null
            || inspection.getFlightPermitValidTo().isAfter(checkAt))
        && (inspection.getPlannedEndAt() == null
            || inspection.getPlannedEndAt().isAfter(checkAt))) {
      inspection.bringForwardForImmediateStart(checkAt);
    }
    if (inspection.getPlannedStartAt() != null
        && checkAt.isBefore(inspection.getPlannedStartAt())
        && isBlockEarlyInspectionStartEnabled()) {
      throw sessionFailure(
          "SCHEDULE_NOT_STARTED", "Cannot start field work before the scheduled start time.");
    }
    Instant flightAt =
        inspection.getPlannedStartAt() != null ? inspection.getPlannedStartAt() : checkAt;
    if (!inspector.hasValidPilotLicense(flightAt)) {
      throw sessionFailure(
          "PILOT_LICENSE_INVALID",
          "Cannot start field work because the pilot license will not be valid at the planned flight time.");
    }
    Drone assignedDrone = null;
    if (inspection.getDroneId() != null) {
      DroneRepository droneRepo = dronesProvider != null ? dronesProvider.getIfAvailable() : null;
      assignedDrone =
          droneRepo != null ? droneRepo.findById(inspection.getDroneId()).orElse(null) : null;
      if (assignedDrone == null
          || assignedDrone.getServiceability() != DroneServiceability.ACTIVE) {
        throw sessionFailure(
            "INVALID_DRONE",
            "Cannot start field work because the assigned drone is missing or no longer active.");
      }
      if (assignedDrone.getRegistrationExpiresAt() != null
          && (!assignedDrone.getRegistrationExpiresAt().isAfter(checkAt)
              || !assignedDrone.getRegistrationExpiresAt().isAfter(flightAt))) {
        throw sessionFailure(
            "DRONE_REGISTRATION_EXPIRED",
            "Cannot start field work because the assigned drone registration has expired.");
      }
      if (!assignedDrone.hasCurrentRegistration(checkAt)
          || !assignedDrone.hasCurrentRegistration(flightAt)
          || !assignedDrone.hasKnownMtow()) {
        throw sessionFailure(
            "DRONE_REGISTRATION_INVALID",
            "Cannot start field work without a current drone registration and known MTOW.");
      }
      if (!inspector.isLicenseClassQualifiedForDrone(
          assignedDrone.hasKnownMtow(), assignedDrone.requiresClassBForSafety())) {
        throw sessionFailure(
            "PILOT_LICENSE_CLASS_INSUFFICIENT",
            "The assigned pilot license class does not qualify for the drone MTOW.");
      }
    }
    if (inspection.getStatus() != InspectionStatus.SCHEDULED
        && inspection.getStatus() != InspectionStatus.FIELD_COMPLETED) {
      throw sessionFailure(
          "INSPECTION_NOT_READY_FOR_FLIGHT",
          "The inspection is not ready for flight, so no session may start.");
    }
    if (inspection.getFindingsConfirmedAt() != null) {
      throw sessionFailure(
          "FINDINGS_ALREADY_CONFIRMED",
          "Reopen confirmed findings before starting an additional field session.");
    }
    FlightPermitPolicy.requireApprovedForFlight(inspection, assignedDrone, checkAt);

    FieldSession session = FieldSession.opening(inspectionId);
    session.recordPreFlightChecklistNote(preFlightChecklistNote);
    if (sessionDate != null
        || (preFlightChecklistSnapshot != null && !preFlightChecklistSnapshot.isEmpty())
        || preFlightConditions != null) {
      session.recordPreFlightDetails(sessionDate, preFlightChecklistSnapshot, preFlightConditions);
    }
    session.start(checkAt);

    inspection.moveTo(InspectionStatus.IN_PROGRESS);
    inspections.save(inspection);
    FieldSession savedSession = sessions.saveAndFlush(session);
    ensureInitialFlight(savedSession);
    recordAudit(
        inspectorId,
        savedSession.getId(),
        "FLIGHT_SESSION_STARTED",
        "IN_PROGRESS",
        "inspectionId=" + inspectionId);
    return savedSession;
  }

  /**
   * Brings an approved, unexpired flight permit start (and future planned start) forward to now for
   * an already-active field session.
   */
  @Transactional
  public Inspection bringForwardPermitForActiveSession(
      UUID inspectorId, UUID inspectionId, UUID sessionId) {
    requireInspector(inspectorId);
    Inspection inspection = lockInspection(inspectionId, inspectorId);
    if (!inspection.isInspectedBy(inspectorId)) {
      throw sessionFailure(SESSION_SCOPE_DENIED, "This inspection is not assigned to you.");
    }
    FieldSession session =
        sessions
            .findByIdAndInspectionId(sessionId, inspectionId)
            .orElseThrow(() -> sessionFailure(SESSION_NOT_FOUND, FIELD_SESSION_NOT_FOUND));
    if (inspection.getStatus() != InspectionStatus.IN_PROGRESS || !session.isInProgress()) {
      throw sessionFailure(
          "FIELD_SESSION_NOT_IN_PROGRESS",
          "The field session must be active before starting field operations immediately.");
    }
    if (!inspection.isFlightPermitApproved()) {
      throw sessionFailure(
          "FLIGHT_PERMIT_REQUIRED",
          "The assigned inspector must upload a valid flight permit before starting the field session.");
    }
    Instant checkAt = DemoClock.now();
    if (inspection.getFlightPermitValidTo() != null
        && !inspection.getFlightPermitValidTo().isAfter(checkAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "FLIGHT_PERMIT_EXPIRED",
          "Cannot start field work because the flight permit has expired.");
    }
    if (inspection.getPlannedEndAt() != null && !inspection.getPlannedEndAt().isAfter(checkAt)) {
      throw sessionFailure(
          "SCHEDULE_WINDOW_EXPIRED",
          "Cannot start field work after the scheduled window has elapsed; ask a manager to reschedule.");
    }
    inspection.bringForwardForImmediateStart(checkAt);
    Inspection saved = inspections.save(inspection);
    recordAudit(
        inspectorId,
        session.getId(),
        "FLIGHT_PERMIT_STARTED_NOW",
        "IN_PROGRESS",
        "inspectionId=" + inspectionId);
    return saved;
  }

  private void ensureInitialFlight(FieldSession session) {
    FieldSessionFlightRepository flightRepo =
        flightsProvider != null ? flightsProvider.getIfAvailable() : null;
    if (flightRepo == null || session.getId() == null) {
      return;
    }
    if (flightRepo.findTopByFieldSessionIdOrderByFlightNumberDesc(session.getId()).isPresent()) {
      return;
    }
    LocalDate defaultFlightDate =
        session.getSessionDate() != null ? session.getSessionDate() : DemoClock.today();
    int nextNumber =
        resolveNextFlightNumber(flightRepo, session.getInspectionId(), session.getId());
    flightRepo.saveAndFlush(
        new FieldSessionFlight(
            session.getId(), session.getInspectionId(), nextNumber, defaultFlightDate, null));
  }

  static int resolveNextFlightNumber(
      FieldSessionFlightRepository flightRepo, UUID inspectionId, UUID sessionId) {
    if (flightRepo == null) {
      return 1;
    }
    int sessionMax =
        sessionId == null
            ? 0
            : flightRepo
                .findTopByFieldSessionIdOrderByFlightNumberDesc(sessionId)
                .map(FieldSessionFlight::getFlightNumber)
                .orElse(0);
    int reportedMax =
        inspectionId == null
            ? 0
            : flightRepo
                .findByInspectionIdOrderByFlightDateAscStartedAtAscFlightNumberAsc(inspectionId)
                .stream()
                .filter(Objects::nonNull)
                .filter(FieldSessionFlight::hasPersistedReport)
                .mapToInt(FieldSessionFlight::getFlightNumber)
                .max()
                .orElse(0);
    return Math.max(sessionMax, reportedMax) + 1;
  }

  @Transactional(readOnly = true)
  public List<FieldSession> listSessions(UUID actorId, UUID inspectionId) {
    ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "User not found"));
    boolean isReviewer =
        actor.hasRole(Roles.MANAGER) || actor.hasRole(Roles.ADMIN) || actor.hasRole(Roles.CUSTOMER);

    if (!isReviewer) {
      requireInspector(actorId);
      Inspection inspection =
          inspections
              .findAssignedByInspector(inspectionId, actorId)
              .orElseThrow(
                  () ->
                      new BusinessException(
                          HttpStatus.NOT_FOUND,
                          "INSPECTION_NOT_FOUND",
                          "Inspection was not found."));
      if (!inspection.isInspectedBy(actorId)) {
        throw new BusinessException(
            HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection was not found.");
      }
      return sessions.findByInspectionIdOrderByCreatedAtAsc(inspection.getId());
    }

    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection was not found."));
    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "INSPECTION_SCOPE_DENIED", "Access denied");
    }
    return sessions.findByInspectionIdOrderByCreatedAtAsc(inspection.getId());
  }

  @Transactional
  public FieldSession abort(UUID inspectorId, UUID inspectionId, UUID sessionId, String reason) {
    requireInspector(inspectorId);
    FieldSession session = requireOwnedOpenSession(inspectionId, sessionId, inspectorId);

    try {
      session.abort(reason, inspectorId, DemoClock.now());
    } catch (IllegalArgumentException exception) {
      throw sessionFailure("ABORT_REASON_REQUIRED", exception.getMessage());
    } catch (IllegalStateException exception) {
      throw new BusinessException(
          HttpStatus.CONFLICT, SESSION_NOT_IN_PROGRESS, exception.getMessage());
    }
    InspectionStatus targetStatus = statusAfterSessionAborted(inspectionId, sessionId);
    FieldSession savedSession = reopenInspection(session, inspectorId, targetStatus);
    recordReliability(inspectorId, inspectionId, sessionId, EventType.ABORT, reason);
    recordAudit(
        inspectorId,
        savedSession.getId(),
        "FLIGHT_SESSION_ABORTED",
        "ABORTED",
        "inspectionId=" + inspectionId);
    if (eventPublisher != null
        && (targetStatus == InspectionStatus.SCHEDULED
            || targetStatus == InspectionStatus.FIELD_COMPLETED)) {
      Inspection inspection = inspections.findById(inspectionId).orElse(null);
      Instant now = DemoClock.now();
      boolean windowExpired =
          inspection != null
              && inspection.getPlannedEndAt() != null
              && now.isAfter(inspection.getPlannedEndAt());
      if (windowExpired) {
        UUID ownerCustomerId = inspection.getOwnerCustomerId();
        eventPublisher.publishEvent(
            new FieldSessionAbortedEvent(
                inspectionId, ownerCustomerId, sessionId, inspectorId, reason, now, true));
      }
    }
    return savedSession;
  }

  @Transactional
  public FieldSession forceAbort(UUID actorId, UUID inspectionId, UUID sessionId, String reason) {
    ActiveUser manager =
        userAccess
            .findActiveUser(actorId)
            .filter(u -> u.hasRole(Roles.MANAGER))
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.FORBIDDEN,
                        SESSION_SCOPE_DENIED,
                        "Only an active Manager may force-abort a field session."));
    Inspection inspection =
        inspections
            .findWithLockById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection was not found."));

    FieldSession session =
        sessions
            .findByIdAndInspectionId(sessionId, inspectionId)
            .orElseThrow(() -> sessionFailure(SESSION_NOT_FOUND, FIELD_SESSION_NOT_FOUND));
    Instant now = DemoClock.now();
    try {
      session.abort(reason, manager.id(), now);
    } catch (IllegalArgumentException exception) {
      throw sessionFailure("ABORT_REASON_REQUIRED", exception.getMessage());
    } catch (IllegalStateException exception) {
      throw new BusinessException(
          HttpStatus.CONFLICT, SESSION_NOT_IN_PROGRESS, exception.getMessage());
    }
    if (inspection.getStatus() == InspectionStatus.IN_PROGRESS) {
      inspection.moveTo(statusAfterSessionAborted(inspectionId, sessionId));
      inspections.save(inspection);
    }
    FieldSession savedSession = sessions.saveAndFlush(session);
    if (inspection.getInspectorId() != null) {
      recordReliability(
          inspection.getInspectorId(), inspectionId, sessionId, EventType.FORCE_ABORT, reason);
    }
    recordAudit(
        manager.id(),
        savedSession.getId(),
        "FLIGHT_SESSION_FORCE_ABORTED",
        "ABORTED",
        "inspectionId=" + inspectionId);
    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new FieldSessionForceAbortedEvent(
              inspectionId,
              inspection.getOwnerCustomerId(),
              sessionId,
              inspection.getInspectorId(),
              manager.id(),
              reason,
              now));
    }
    return savedSession;
  }

  private void recordAudit(
      UUID actorId, UUID sessionId, String action, String outcome, String detail) {
    if (auditPort.isPresent() && actorId != null && sessionId != null) {
      auditPort
          .get()
          .recordPlatformAction(actorId, "FIELD_SESSION", sessionId, action, outcome, detail);
    }
  }

  private void recordReliability(
      UUID inspectorId, UUID inspectionId, UUID sessionId, EventType eventType, String reason) {
    if (reliabilityEventsProvider == null || inspectorId == null) {
      return;
    }
    InspectorReliabilityEventRepository repo = reliabilityEventsProvider.getIfAvailable();
    if (repo != null) {
      repo.save(
          new InspectorReliabilityEvent(
              inspectorId, inspectionId, sessionId, eventType, reason, DemoClock.now()));
    }
  }

  @Transactional
  public FieldSession complete(
      UUID inspectorId, UUID inspectionId, UUID sessionId, String outcomeNotes) {
    return complete(inspectorId, inspectionId, sessionId, outcomeNotes, null);
  }

  @Transactional
  public FieldSession complete(
      UUID inspectorId,
      UUID inspectionId,
      UUID sessionId,
      String outcomeNotes,
      List<ChecklistItemSnapshot> postFlightChecklistSnapshot) {
    if (outcomeNotes == null || outcomeNotes.isBlank()) {
      throw sessionFailure(
          "SESSION_OUTCOME_REQUIRED", "Record the completed field-session outcome.");
    }
    requireInspector(inspectorId);
    Inspection inspection = lockInspection(inspectionId, inspectorId);
    if (!inspection.isInspectedBy(inspectorId)) {
      throw sessionFailure(SESSION_SCOPE_DENIED, "This inspection is not assigned to you.");
    }
    FieldSession session =
        sessions
            .findByIdAndInspectionId(sessionId, inspectionId)
            .orElseThrow(() -> sessionFailure(SESSION_NOT_FOUND, FIELD_SESSION_NOT_FOUND));
    if (!session.isOpen() || !session.isInProgress()) {
      throw sessionFailure(SESSION_NOT_IN_PROGRESS, "This session is not in progress.");
    }
    if (inspection.getStatus() != InspectionStatus.IN_PROGRESS) {
      throw sessionFailure(SESSION_NOT_IN_PROGRESS, "The inspection has no active field session.");
    }
    try {
      session.complete(outcomeNotes, DemoClock.now());
      if (postFlightChecklistSnapshot != null && !postFlightChecklistSnapshot.isEmpty()) {
        session.recordPostFlightSnapshot(postFlightChecklistSnapshot);
      }
      if (droneHubServiceProvider != null) {
        InspectionDroneHubService droneHubService = droneHubServiceProvider.getIfAvailable();
        if (droneHubService != null) {
          droneHubService.capturePendingLiveTelemetry(session);
        }
      }
      inspection.completeFieldSession();
    } catch (IllegalArgumentException exception) {
      throw sessionFailure("SESSION_OUTCOME_REQUIRED", exception.getMessage());
    } catch (IllegalStateException exception) {
      throw sessionFailure(SESSION_NOT_IN_PROGRESS, exception.getMessage());
    }
    inspections.saveAndFlush(inspection);
    FieldSession savedSession = sessions.saveAndFlush(session);
    publishFieldSessionCompletedEvent(inspection, savedSession, outcomeNotes);
    recordAudit(
        inspectorId,
        savedSession.getId(),
        "FLIGHT_SESSION_COMPLETED",
        "FIELD_COMPLETED",
        "inspectionId=" + inspectionId);
    return savedSession;
  }

  @Transactional
  public FieldSession updatePostFlight(
      UUID inspectorId,
      UUID inspectionId,
      UUID sessionId,
      String outcomeNotes,
      List<ChecklistItemSnapshot> postFlightChecklistSnapshot) {
    if (outcomeNotes == null || outcomeNotes.isBlank()) {
      throw sessionFailure(
          "SESSION_OUTCOME_REQUIRED", "Record the completed field-session outcome.");
    }
    requireInspector(inspectorId);
    Inspection inspection = lockInspection(inspectionId, inspectorId);
    if (!inspection.isInspectedBy(inspectorId)) {
      throw sessionFailure(SESSION_SCOPE_DENIED, "This inspection is not assigned to you.");
    }
    if (inspection.getStatus() != InspectionStatus.FIELD_COMPLETED) {
      throw sessionFailure(
          "POST_FLIGHT_LOCKED",
          "Post-flight checklist is locked because the inspection is no longer in FIELD_COMPLETED status.");
    }
    InspectionReportRepository reportRepo =
        reportsProvider == null ? null : reportsProvider.getIfAvailable();
    if (reportRepo != null) {
      InspectionReport latestReport =
          reportRepo.findFirstByInspectionIdOrderByVersionNoDesc(inspectionId).orElse(null);
      if (latestReport != null
          && (latestReport.getStatus() == ReportStatus.SUBMITTED
              || latestReport.getStatus() == ReportStatus.APPROVED
              || latestReport.getStatus() == ReportStatus.PUBLISHED
              || latestReport.getStatus() == ReportStatus.SUPERSEDED)) {
        throw sessionFailure(
            "POST_FLIGHT_LOCKED",
            "Post-flight checklist is locked while a report is submitted, approved, or published.");
      }
    }
    FieldSession session =
        sessions
            .findByIdAndInspectionId(sessionId, inspectionId)
            .orElseThrow(() -> sessionFailure(SESSION_NOT_FOUND, FIELD_SESSION_NOT_FOUND));
    if (!FieldSession.FIELD_COMPLETED.equals(session.getStatus())) {
      throw sessionFailure(
          "SESSION_NOT_COMPLETED",
          "Only a completed field session can update post-flight details.");
    }
    try {
      session.updatePostFlight(outcomeNotes, postFlightChecklistSnapshot);
    } catch (IllegalArgumentException exception) {
      throw sessionFailure("SESSION_OUTCOME_REQUIRED", exception.getMessage());
    } catch (IllegalStateException exception) {
      throw sessionFailure("SESSION_NOT_COMPLETED", exception.getMessage());
    }
    return sessions.saveAndFlush(session);
  }

  private void publishFieldSessionCompletedEvent(
      Inspection inspection, FieldSession session, String outcomeNotes) {
    if (eventPublisher == null) {
      return;
    }
    long durationMinutes = 1;
    if (session.getStartedAt() != null && session.getEndedAt() != null) {
      long mins = Duration.between(session.getStartedAt(), session.getEndedAt()).toMinutes();
      durationMinutes = Math.max(1, mins);
    }

    String missionTitle = "Đợt kiểm tra thực địa";
    String location = "Hiện trường";
    String assetCategory = "Kiểm tra thực địa";
    String droneModel = "UAV";
    String droneSerialNumber = null;

    if (reportContextAccessProvider != null) {
      var contextAccess = reportContextAccessProvider.getIfAvailable();
      if (contextAccess != null) {
        var identity =
            contextAccess.find(
                inspection.getOwnerCustomerId(), inspection.getAssetId(), inspection.getDroneId());
        if (identity.isPresent()) {
          var id = identity.get();
          if (id.assetName() != null && !id.assetName().isBlank()) {
            missionTitle = id.assetName();
          }
          if (id.assetLocation() != null && !id.assetLocation().isBlank()) {
            location = id.assetLocation();
          }
          if (id.assetCategory() != null && !id.assetCategory().isBlank()) {
            assetCategory = id.assetCategory();
          }
          if (id.droneModel() != null && !id.droneModel().isBlank()) {
            droneModel = id.droneModel();
          }
          droneSerialNumber = id.droneSerialNumber();
        }
      }
    }

    String inspectionType =
        inspection.getInspectionType() != null
            ? inspection.getInspectionType().name()
            : assetCategory;

    String baseFlightCode =
        "FL-INSP-"
            + inspection.getId().toString().substring(0, 8).toUpperCase()
            + (session.getId() != null
                ? "-" + session.getId().toString().substring(0, 4).toUpperCase()
                : "");
    java.time.LocalDate fallbackFlightDate =
        session.getSessionDate() != null
            ? session.getSessionDate()
            : session.getStartedAt() != null
                ? session.getStartedAt().atZone(java.time.ZoneOffset.UTC).toLocalDate()
                : DemoClock.today();

    if (userAccess != null && inspection.getInspectorId() != null) {
      try {
        FieldSessionFlightRepository flightRepo =
            flightsProvider != null ? flightsProvider.getIfAvailable() : null;
        List<FieldSessionFlight> completedFlights =
            flightRepo != null && session.getId() != null
                ? flightRepo.findByFieldSessionIdOrderByFlightNumberAsc(session.getId()).stream()
                    .filter(FieldSessionFlight::hasPersistedReport)
                    .toList()
                : List.of();
        if (!completedFlights.isEmpty()) {
          for (FieldSessionFlight flight : completedFlights) {
            int mins =
                flight.getFlightDurationSeconds() != null && flight.getFlightDurationSeconds() > 0
                    ? Math.max(1, (int) Math.round(flight.getFlightDurationSeconds() / 60.0))
                    : (int) durationMinutes;
            String perFlightCode = baseFlightCode + "-F" + flight.getFlightNumber();
            String labelSuffix =
                flight.getFlightLabel() != null && !flight.getFlightLabel().isBlank()
                    ? " · " + flight.getFlightLabel()
                    : "";
            userAccess.recordInspectorFlightLog(
                inspection.getInspectorId(),
                perFlightCode,
                flight.getFlightDate() != null ? flight.getFlightDate() : fallbackFlightDate,
                missionTitle + labelSuffix,
                droneModel,
                droneSerialNumber,
                location,
                mins,
                inspectionType,
                flight.getFlightReportNote() != null && !flight.getFlightReportNote().isBlank()
                    ? flight.getFlightReportNote()
                    : outcomeNotes);
          }
        } else {
          userAccess.recordInspectorFlightLog(
              inspection.getInspectorId(),
              baseFlightCode,
              fallbackFlightDate,
              missionTitle,
              droneModel,
              droneSerialNumber,
              location,
              (int) durationMinutes,
              inspectionType,
              outcomeNotes);
        }
      } catch (Exception ex) {
        // Do not fail session completion if profile flight log recording encounters an issue
      }
    }

    eventPublisher.publishEvent(
        new FieldSessionCompletedEvent(
            inspection.getId(),
            session.getId(),
            inspection.getOwnerCustomerId(),
            inspection.getInspectorId(),
            inspection.getDroneId(),
            inspection.getAssetId(),
            session.getStartedAt(),
            session.getEndedAt(),
            durationMinutes,
            inspectionType,
            outcomeNotes,
            missionTitle,
            location,
            assetCategory,
            droneModel,
            droneSerialNumber));
  }

  private FieldSession reopenInspection(
      FieldSession session, UUID inspectorId, InspectionStatus targetStatus) {
    inspections
        .findAssignedByInspectorWithLock(session.getInspectionId(), inspectorId)
        .ifPresent(
            inspection -> {
              if (inspection.getStatus() == InspectionStatus.IN_PROGRESS) {
                inspection.moveTo(targetStatus);
                inspections.save(inspection);
              }
            });
    return sessions.saveAndFlush(session);
  }

  private InspectionStatus statusAfterSessionAborted(UUID inspectionId, UUID abortedSessionId) {
    boolean hasPriorCompletedSession =
        sessions.findByInspectionIdOrderByCreatedAtAsc(inspectionId).stream()
            .anyMatch(
                existing ->
                    !Objects.equals(existing.getId(), abortedSessionId)
                        && FieldSession.FIELD_COMPLETED.equals(existing.getStatus()));
    return hasPriorCompletedSession ? InspectionStatus.FIELD_COMPLETED : InspectionStatus.SCHEDULED;
  }

  private void requireNoOpenSession(UUID inspectionId) {
    boolean open =
        sessions.findByInspectionIdOrderByCreatedAtAsc(inspectionId).stream()
            .anyMatch(FieldSession::isOpen);
    if (open) {
      throw sessionFailure(
          "SESSION_ALREADY_IN_PROGRESS", "This inspection already has an open field session.");
    }
  }

  private FieldSession requireOwnedOpenSession(
      UUID inspectionId, UUID sessionId, UUID inspectorId) {
    Inspection inspection =
        inspections
            .findAssignedByInspector(inspectionId, inspectorId)
            .orElseThrow(() -> sessionFailure(SESSION_NOT_FOUND, FIELD_SESSION_NOT_FOUND));
    FieldSession session =
        sessions
            .findByIdAndInspectionId(sessionId, inspectionId)
            .orElseThrow(() -> sessionFailure(SESSION_NOT_FOUND, FIELD_SESSION_NOT_FOUND));
    if (!inspection.isInspectedBy(inspectorId)) {
      throw sessionFailure(SESSION_SCOPE_DENIED, "This field session is not assigned to you.");
    }
    return session;
  }

  private Inspection lockInspection(UUID inspectionId, UUID inspectorId) {
    return inspections
        .findAssignedByInspectorWithLock(inspectionId, inspectorId)
        .orElseThrow(
            () ->
                new BusinessException(
                    HttpStatus.NOT_FOUND, "INSPECTION_NOT_FOUND", "Inspection was not found."));
  }

  private void requireInspector(UUID inspectorId) {
    userAccess
        .findActiveUser(inspectorId)
        .filter(candidate -> candidate.hasRole(Roles.INSPECTOR))
        .orElseThrow(
            () ->
                new BusinessException(
                    HttpStatus.FORBIDDEN,
                    SESSION_SCOPE_DENIED,
                    "Only an active Inspector may manage a field session."));
  }

  private static BusinessException sessionFailure(String code, String detail) {
    return new BusinessException(HttpStatus.CONFLICT, code, detail);
  }
}
