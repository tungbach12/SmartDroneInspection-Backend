package com.smartdroneinspection.inspections.domain;

import com.smartdroneinspection.inspections.api.dto.FieldSessionChecklistDto.ChecklistItemSnapshot;
import com.smartdroneinspection.inspections.api.dto.FieldSessionChecklistDto.PreFlightConditions;
import com.smartdroneinspection.shared.DemoClock;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A field session under one inspection. MF3 evidence may be attributed to the session it came from.
 *
 * <p>The status vocabulary is a {@code String} rather than an enum so this class does not widen the
 * migration contract that {@code ck_field_sessions_status} already fixed; the values below are the
 * only ones the database accepts.
 */
@Entity
@Table(name = "field_sessions")
public class FieldSession {

  public static final String PLANNED = "PLANNED";
  public static final String IN_PROGRESS = "IN_PROGRESS";
  public static final String FIELD_COMPLETED = "FIELD_COMPLETED";

  public static final String ABORTED = "ABORTED";

  @Id @GeneratedValue private UUID id;

  @Column(name = "inspection_id", nullable = false)
  private UUID inspectionId;

  @Column(nullable = false, length = 24)
  private String status;

  @Column(name = "started_at")
  private Instant startedAt;

  @Column(name = "ended_at")
  private Instant endedAt;

  @Column(name = "abort_reason", length = 2000)
  private String abortReason;

  @Column(name = "outcome_notes", length = 4000)
  private String outcomeNotes;

  @Column(name = "pre_flight_checklist_note", length = 2000)
  private String preFlightChecklistNote;

  @Column(name = "session_date")
  private LocalDate sessionDate;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "pre_flight_checklist_snapshot", columnDefinition = "jsonb", nullable = false)
  private List<ChecklistItemSnapshot> preFlightChecklistSnapshot = new ArrayList<>();

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "pre_flight_conditions", columnDefinition = "jsonb")
  private PreFlightConditions preFlightConditions;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "post_flight_checklist_snapshot", columnDefinition = "jsonb", nullable = false)
  private List<ChecklistItemSnapshot> postFlightChecklistSnapshot = new ArrayList<>();

  @OneToMany(fetch = FetchType.EAGER)
  @JoinColumn(name = "field_session_id", insertable = false, updatable = false)
  @OrderBy("flightNumber ASC")
  private List<FieldSessionFlight> flights = new ArrayList<>();

  @Transient private FieldSessionFlight transientFlightReport;
  @Transient private boolean transientCleared;

  @Column(name = "hung_notified_at")
  private Instant hungNotifiedAt;

  @Column(name = "aborted_by_user_id")
  private UUID abortedByUserId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected FieldSession() {}

  public FieldSession(UUID inspectionId, String status, Instant startedAt) {
    this.inspectionId = inspectionId;
    this.status = status;
    this.startedAt = startedAt;
    this.createdAt = DemoClock.now();
    this.updatedAt = createdAt;
  }

  public void recordPreFlightChecklistNote(String note) {
    if (note == null || note.isBlank()) {
      throw new IllegalArgumentException("Pre-flight checklist note is required");
    }
    this.preFlightChecklistNote = note.trim();
  }

  public void recordPreFlightDetails(
      LocalDate sessionDate, List<ChecklistItemSnapshot> snapshot, PreFlightConditions conditions) {
    this.sessionDate = sessionDate != null ? sessionDate : DemoClock.today();
    this.preFlightChecklistSnapshot =
        snapshot == null ? new ArrayList<>() : new ArrayList<>(snapshot);
    this.preFlightConditions = conditions;
  }

  public void recordPostFlightSnapshot(List<ChecklistItemSnapshot> snapshot) {
    this.postFlightChecklistSnapshot =
        snapshot == null ? new ArrayList<>() : new ArrayList<>(snapshot);
  }

  public void start(Instant startedAt) {
    if (!IN_PROGRESS.equals(status) && !PLANNED.equals(status)) {
      throw new IllegalStateException("Only a planned or in-progress session can be started");
    }
    this.startedAt = Objects.requireNonNull(startedAt, "Session start time is required");
    if (this.sessionDate == null) {
      this.sessionDate = startedAt.atZone(java.time.ZoneOffset.UTC).toLocalDate();
    }
    this.status = IN_PROGRESS;
    this.updatedAt = startedAt;
  }

  public void abort(String abortReason) {
    abort(abortReason, null);
  }

  public void abort(String abortReason, UUID actorUserId) {
    abort(abortReason, actorUserId, DemoClock.now());
  }

  public void abort(String abortReason, UUID actorUserId, Instant abortedAt) {
    requireOpenSession();
    this.abortReason = requireReason(abortReason);
    this.abortedByUserId = actorUserId;
    this.status = ABORTED;
    this.endedAt = resolveEndedAt(abortedAt);
    this.updatedAt = endedAt;
  }

  public void markHungNotified(Instant at) {
    this.hungNotifiedAt = Objects.requireNonNull(at, "Timestamp is required");
    this.updatedAt = DemoClock.now();
  }

  public Instant getHungNotifiedAt() {
    return hungNotifiedAt;
  }

  public UUID getAbortedByUserId() {
    return abortedByUserId;
  }

  public void complete(String outcomeNotes) {
    complete(outcomeNotes, DemoClock.now());
  }

  public void complete(String outcomeNotes, Instant completedAt) {
    if (!IN_PROGRESS.equals(status)) {
      throw new IllegalStateException("Only an in-progress session can be completed");
    }
    this.outcomeNotes = requireReason(outcomeNotes);
    this.status = FIELD_COMPLETED;
    this.endedAt = resolveEndedAt(completedAt);
    this.updatedAt = endedAt;
  }

  public void updatePostFlight(String outcomeNotes, List<ChecklistItemSnapshot> snapshot) {
    if (!FIELD_COMPLETED.equals(status)) {
      throw new IllegalStateException("Only a completed session can update post-flight details");
    }
    this.outcomeNotes = requireReason(outcomeNotes);
    this.postFlightChecklistSnapshot =
        snapshot == null ? new ArrayList<>() : new ArrayList<>(snapshot);
    this.updatedAt = DemoClock.now();
  }

  private Instant resolveEndedAt(Instant candidate) {
    Instant resolved = candidate != null ? candidate : DemoClock.now();
    if (this.startedAt != null && resolved.isBefore(this.startedAt)) {
      return this.startedAt;
    }
    return resolved;
  }

  private void requireOpenSession() {
    if (!IN_PROGRESS.equals(status)) {
      throw new IllegalStateException("Only a session in progress can be closed");
    }
  }

  private static String requireReason(String reason) {
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("A reason is required");
    }
    return reason.trim();
  }

  public static FieldSession opening(UUID inspectionId) {
    return new FieldSession(inspectionId, PLANNED, null);
  }

  public boolean isOpen() {
    return PLANNED.equals(status) || IN_PROGRESS.equals(status);
  }

  public boolean isInProgress() {
    return IN_PROGRESS.equals(status);
  }

  public UUID getId() {
    return id;
  }

  public UUID getInspectionId() {
    return inspectionId;
  }

  public String getStatus() {
    return status;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getEndedAt() {
    return endedAt;
  }

  /** Retained for response compatibility; postponement is no longer a field-session state. */
  public String getPostponementReason() {
    return null;
  }

  public String getAbortReason() {
    return abortReason;
  }

  public String getOutcomeNotes() {
    return outcomeNotes;
  }

  public String getPreFlightChecklistNote() {
    return preFlightChecklistNote;
  }

  public LocalDate getSessionDate() {
    return sessionDate;
  }

  public List<ChecklistItemSnapshot> getPreFlightChecklistSnapshot() {
    return preFlightChecklistSnapshot == null ? List.of() : List.copyOf(preFlightChecklistSnapshot);
  }

  public PreFlightConditions getPreFlightConditions() {
    return preFlightConditions;
  }

  public List<ChecklistItemSnapshot> getPostFlightChecklistSnapshot() {
    return postFlightChecklistSnapshot == null
        ? List.of()
        : List.copyOf(postFlightChecklistSnapshot);
  }

  public boolean hasFlightReport() {
    return hasPersistedFlightReport();
  }

  public void recordFlightReport(
      String telemetrySource,
      Integer durationSeconds,
      Double distanceFlownMeters,
      Double maxAltitudeMeters,
      Integer startBatteryPercent,
      Integer endBatteryPercent,
      String finalState,
      String note,
      String flightTraceJson) {
    recordFlightReport(
        telemetrySource,
        durationSeconds,
        distanceFlownMeters,
        maxAltitudeMeters,
        startBatteryPercent,
        endBatteryPercent,
        finalState,
        note,
        flightTraceJson,
        null);
  }

  public void recordFlightReport(
      String telemetrySource,
      Integer durationSeconds,
      Double distanceFlownMeters,
      Double maxAltitudeMeters,
      Integer startBatteryPercent,
      Integer endBatteryPercent,
      String finalState,
      String note,
      String flightTraceJson,
      String debugLogJson) {
    ensureTelemetry()
        .recordReport(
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
            flightTraceJson,
            debugLogJson);
    this.updatedAt = DemoClock.now();
  }

  public void recordFlightVideoEvidenceId(UUID evidenceId) {
    ensureTelemetry().recordVideoEvidenceId(evidenceId);
    this.updatedAt = DemoClock.now();
  }

  public void clearFlightReport() {
    this.transientFlightReport = null;
    this.transientCleared = true;
    this.updatedAt = DemoClock.now();
  }

  public void removeFlight(UUID flightId) {
    if (flights != null && flightId != null) {
      flights.removeIf(candidate -> candidate != null && flightId.equals(candidate.getId()));
    }
    if (transientFlightReport != null
        && flightId != null
        && flightId.equals(transientFlightReport.getId())) {
      this.transientFlightReport = null;
    }
  }

  public void syncFlightReportFrom(FieldSessionFlight flight) {
    if (flight == null || !flight.hasPersistedReport()) {
      clearFlightReport();
      return;
    }
    this.transientCleared = false;
    this.transientFlightReport = flight;
    this.updatedAt = DemoClock.now();
  }

  private FieldSessionFlight ensureTelemetry() {
    this.transientCleared = false;
    if (this.transientFlightReport == null) {
      FieldSessionFlight buffer = FieldSessionFlight.inMemoryTelemetryBuffer(inspectionId);
      FieldSessionFlight existing = resolvePersistedTelemetryFlight();
      if (existing != null) {
        if (existing.hasPersistedReport()) {
          buffer.recordReport(
              existing.getTelemetrySource(),
              existing.getStartedAt(),
              existing.getEndedAt(),
              existing.getFlightDurationSeconds(),
              existing.getDistanceFlownMeters() != null
                  ? existing.getDistanceFlownMeters().doubleValue()
                  : null,
              existing.getMaxAltitudeMeters() != null
                  ? existing.getMaxAltitudeMeters().doubleValue()
                  : null,
              existing.getStartBatteryPercent(),
              existing.getEndBatteryPercent(),
              existing.getFlightFinalState(),
              existing.getFlightReportNote(),
              existing.getFlightTraceJson(),
              existing.getDebugLogJson());
        }
        if (existing.getFlightVideoEvidenceId() != null) {
          buffer.recordVideoEvidenceId(existing.getFlightVideoEvidenceId());
        }
      }
      this.transientFlightReport = buffer;
    }
    return this.transientFlightReport;
  }

  private FieldSessionFlight resolveEffectiveTelemetryFlight() {
    if (transientCleared) {
      return null;
    }
    if (transientFlightReport != null) {
      return transientFlightReport;
    }
    return resolvePersistedTelemetryFlight();
  }

  private FieldSessionFlight resolvePersistedTelemetryFlight() {
    if (flights == null || flights.isEmpty()) {
      return null;
    }
    FieldSessionFlight latestReported = null;
    FieldSessionFlight latestVideo = null;
    for (FieldSessionFlight flight : flights) {
      if (flight == null) {
        continue;
      }
      if (flight.hasPersistedReport()) {
        latestReported = flight;
      }
      if (flight.getFlightVideoEvidenceId() != null) {
        latestVideo = flight;
      }
    }
    return latestReported != null ? latestReported : latestVideo;
  }

  public boolean hasPersistedFlightReport() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source != null && source.hasPersistedReport();
  }

  public String getTelemetrySource() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getTelemetrySource();
  }

  public Integer getFlightDurationSeconds() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getFlightDurationSeconds();
  }

  public java.math.BigDecimal getDistanceFlownMeters() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getDistanceFlownMeters();
  }

  public java.math.BigDecimal getMaxAltitudeMeters() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getMaxAltitudeMeters();
  }

  public Integer getStartBatteryPercent() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getStartBatteryPercent();
  }

  public Integer getEndBatteryPercent() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getEndBatteryPercent();
  }

  public String getFlightFinalState() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getFlightFinalState();
  }

  public String getFlightReportNote() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getFlightReportNote();
  }

  public String getFlightTraceJson() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getFlightTraceJson();
  }

  public String getDebugLogJson() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    return source == null ? null : source.getDebugLogJson();
  }

  public UUID getFlightVideoEvidenceId() {
    FieldSessionFlight source = resolveEffectiveTelemetryFlight();
    if (source != null && source.getFlightVideoEvidenceId() != null) {
      return source.getFlightVideoEvidenceId();
    }
    FieldSessionFlight persisted = transientCleared ? null : resolvePersistedTelemetryFlight();
    return persisted == null ? null : persisted.getFlightVideoEvidenceId();
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
