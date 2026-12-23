package com.smartdroneinspection.inspections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.assets.AssetTestFixture;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.repository.AssetCategoryRepository;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.inspections.api.dto.FieldSessionChecklistDto.ChecklistItemSnapshot;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.service.InspectionFieldSessionService;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Field-session state transitions, scoping, and validation. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class InspectionFieldSessionServiceTest {

  private static final Instant PLANNED_START = Instant.now().plus(1, ChronoUnit.DAYS);
  private static final Instant VALID_EXPIRY = Instant.now().plus(365, ChronoUnit.DAYS);

  @Autowired InspectionRepository inspections;
  @Autowired FieldSessionRepository sessions;
  @Autowired UserRepository users;
  @Autowired AssetRepository assets;
  @Autowired AssetCategoryRepository categories;
  @Autowired DroneRepository drones;
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired UserAccess userAccess;
  @Autowired EntityManager entityManager;
  @Autowired InspectionFieldSessionService service;

  private UUID ownerCustomerId;
  private UUID otherOrganizationId;
  private UUID inspectorId;
  private UUID reviewerId;
  private UUID assetId;
  private UUID droneId;
  private UUID inspectionId;
  private long initialSessionCount;

  @BeforeEach
  void setUp() {
    AssetTestFixture.Data fixture = new AssetTestFixture(categories, assets, users).create();
    ownerCustomerId = fixture.clientId();
    otherOrganizationId = fixture.otherClientId();
    reviewerId = createUser(UserRole.CUSTOMER, "reviewer");
    inspectorId = createUser(UserRole.INSPECTOR, "inspector");
    var pilotProfile = new com.smartdroneinspection.users.domain.InspectorProfile(inspectorId);
    pilotProfile.updatePilotLicense("LIC-VALID-01", "CLASS_B", VALID_EXPIRY, "licenses/pilot.pdf");
    jdbcTemplate.update(
        "INSERT INTO inspector_profiles (user_id, pilot_license_number, pilot_license_class, pilot_license_expires_at, pilot_license_file_key) VALUES (?, ?, ?, ?, ?)",
        inspectorId,
        pilotProfile.getPilotLicenseNumber(),
        pilotProfile.getPilotLicenseClass(),
        Timestamp.from(pilotProfile.getPilotLicenseExpiresAt()),
        pilotProfile.getPilotLicenseFileKey());

    assetId =
        assets
            .saveAndFlush(
                new Asset(
                    ownerCustomerId,
                    fixture.categoryId(),
                    "ASSET-SESSION-" + UUID.randomUUID(),
                    "Session asset",
                    null,
                    "Inspection location",
                    null,
                    null,
                    null,
                    reviewerId))
            .getId();
    Drone readyDrone =
        new Drone(
            ownerCustomerId,
            "READY-DRONE-" + UUID.randomUUID(),
            "Mavic 3",
            "DJI",
            "{\"mtowKg\":1.05}",
            com.smartdroneinspection.assets.domain.enums.DroneServiceability.ACTIVE,
            null,
            "REG-VALID-01",
            "drones/registration.pdf",
            VALID_EXPIRY);
    droneId = drones.saveAndFlush(readyDrone).getId();
    inspectionId = createReadyInspection();
    initialSessionCount =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM field_sessions WHERE inspection_id = ?",
            Long.class,
            inspectionId);
  }

  @Test
  void theAssignedInspectorStartsASession() {
    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");

    assertThat(session.getStatus()).isEqualTo("IN_PROGRESS");
    assertThat(session.getInspectionId()).isEqualTo(inspectionId);
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM field_sessions WHERE inspection_id = ?",
                Long.class,
                inspectionId))
        .isEqualTo(initialSessionCount + 1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM field_session_flights WHERE field_session_id = ? AND flight_number = 1",
                Long.class,
                session.getId()))
        .isEqualTo(1L);
  }

  @Test
  void fieldSessionCannotStartAfterPilotLicenseExpires() {
    jdbcTemplate.update(
        "UPDATE inspector_profiles SET pilot_license_expires_at = ? WHERE user_id = ?",
        Timestamp.from(Instant.now().minus(1, ChronoUnit.SECONDS)),
        inspectorId);
    entityManager.clear();

    assertThatThrownBy(() -> service.start(inspectorId, inspectionId, "Ready at the gate"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("PILOT_LICENSE_INVALID"));
    assertNoSessionStarted();
  }

  @Test
  void fieldSessionCannotStartAfterDroneRegistrationExpires() {
    jdbcTemplate.update(
        "UPDATE drones SET registration_expires_at = ? WHERE id = ?",
        Timestamp.from(Instant.now().minus(1, ChronoUnit.SECONDS)),
        droneId);
    entityManager.clear();

    assertThatThrownBy(() -> service.start(inspectorId, inspectionId, "Ready at the gate"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code())
                    .isEqualTo("DRONE_REGISTRATION_EXPIRED"));
    assertNoSessionStarted();
  }

  @Test
  void anInspectionWithoutFlightPermitCannotStart() {
    jdbcTemplate.update(
        "DELETE FROM inspection_flight_permits WHERE inspection_id = ?", inspectionId);
    entityManager.clear();

    assertThatThrownBy(() -> service.start(inspectorId, inspectionId, "Ready at the gate"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("FLIGHT_PERMIT_REQUIRED"));
    assertNoSessionStarted();
  }

  @Test
  void anInspectionThatIsNotReadyForFlightCannotStart() {
    jdbcTemplate.update("UPDATE inspections SET status = 'CANCELLED' WHERE id = ?", inspectionId);
    entityManager.clear();

    assertThatThrownBy(() -> service.start(inspectorId, inspectionId, "Ready at the gate"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code())
                    .isEqualTo("INSPECTION_NOT_READY_FOR_FLIGHT"));
    assertNoSessionStarted();
  }

  @Test
  void aSessionCanStartAgainWhenInspectionIsFieldCompleted() {
    FieldSession first = service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
    service.complete(inspectorId, inspectionId, first.getId(), "First flight completed");
    assertThat(statusOfInspection()).isEqualTo("FIELD_COMPLETED");

    FieldSession second = service.start(inspectorId, inspectionId, "Second flight planned");
    assertThat(second.getStatus()).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
  }

  @Test
  void abortingOrForceAbortingASecondSessionPreservesFieldCompletedStatus() {
    FieldSession first = service.start(inspectorId, inspectionId, "First flight");
    service.complete(inspectorId, inspectionId, first.getId(), "First flight completed");
    assertThat(statusOfInspection()).isEqualTo("FIELD_COMPLETED");

    FieldSession second = service.start(inspectorId, inspectionId, "Second day flight");
    service.abort(inspectorId, inspectionId, second.getId(), "Sudden rainstorm");
    assertThat(sessionStatus(second.getId())).isEqualTo("ABORTED");
    assertThat(statusOfInspection()).isEqualTo("FIELD_COMPLETED");

    FieldSession third = service.start(inspectorId, inspectionId, "Third day flight");
    UUID managerId = createUser(UserRole.MANAGER, "manager");
    service.forceAbort(managerId, inspectionId, third.getId(), "Session hung");
    assertThat(sessionStatus(third.getId())).isEqualTo("ABORTED");
    assertThat(statusOfInspection()).isEqualTo("FIELD_COMPLETED");
  }

  @Test
  void forceAbortSucceedsFromColdPersistenceContextWhenFlightPermitExists() {
    FieldSession started = service.start(inspectorId, inspectionId, "Pre-flight ready");
    UUID managerId = createUser(UserRole.MANAGER, "cold-ctx-manager");
    entityManager.flush();
    entityManager.clear();

    FieldSession aborted =
        service.forceAbort(managerId, inspectionId, started.getId(), "Hung session");

    assertThat(aborted.getStatus()).isEqualTo("ABORTED");
    assertThat(statusOfInspection()).isEqualTo("SCHEDULED");
  }

  @Test
  void anotherInspectorCannotStartThisSession() {
    UUID otherInspectorId = createUser(UserRole.INSPECTOR, "other-inspector");

    assertThatThrownBy(() -> service.start(otherInspectorId, inspectionId, "Ready at the gate"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("INSPECTION_NOT_FOUND"));
    assertNoSessionStarted();
  }

  @Test
  void anInspectorFromAnotherOrganizationStartsNothing() {
    UUID outsiderId = createUser(UserRole.INSPECTOR, "outsider");

    assertThatThrownBy(() -> service.start(outsiderId, inspectionId, "Ready at the gate"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("INSPECTION_NOT_FOUND"));
    assertNoSessionStarted();
  }

  @Test
  void aBlankPreFlightNoteCannotStart() {
    assertThatThrownBy(() -> service.start(inspectorId, inspectionId, "   "))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code())
                    .isEqualTo("PREFLIGHT_CHECKLIST_REQUIRED"));
    assertNoSessionStarted();
  }

  @Test
  void aSecondStartIsRefusedWhileTheFirstSessionIsStillOpen() {
    service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");

    assertThatThrownBy(
            () -> service.start(inspectorId, inspectionId, "Confirmed bridge is accessible"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code())
                    .isEqualTo("SESSION_ALREADY_IN_PROGRESS"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM field_sessions WHERE inspection_id = ?",
                Long.class,
                inspectionId))
        .isEqualTo(initialSessionCount + 1);
  }

  @Test
  void abortingRecordsTheReasonAndReturnsTheInspectionToScheduled() {
    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");

    service.abort(inspectorId, inspectionId, session.getId(), "Structure found unsafe on site");

    assertThat(sessionStatus(session.getId())).isEqualTo("ABORTED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT abort_reason FROM field_sessions WHERE id = ?",
                String.class,
                session.getId()))
        .isEqualTo("Structure found unsafe on site");
    assertThat(statusOfInspection()).isEqualTo("SCHEDULED");
  }

  @Test
  void anInspectionMayBeStartedAgainAfterAnAbort() {
    FieldSession first = service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
    service.abort(inspectorId, inspectionId, first.getId(), "Heavy rain and high wind");

    FieldSession second =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");

    assertThat(second.getId()).isNotEqualTo(first.getId());
    assertThat(sessionStatus(second.getId())).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
  }

  @Test
  void abortingWithoutAReasonIsRefused() {
    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");

    assertThatThrownBy(() -> service.abort(inspectorId, inspectionId, session.getId(), "  "))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("ABORT_REASON_REQUIRED"));
    assertThat(sessionStatus(session.getId())).isEqualTo("IN_PROGRESS");
  }

  @Test
  void normalCompletionReturnsTheInspectionToMf3WithRecordedOutcome() {
    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");

    FieldSession completed =
        service.complete(inspectorId, inspectionId, session.getId(), "East span surveyed");

    assertThat(completed.getStatus()).isEqualTo("FIELD_COMPLETED");
    assertThat(completed.getEndedAt()).isNotNull();
    assertThat(completed.getOutcomeNotes()).isEqualTo("East span surveyed");
    assertThat(statusOfInspection()).isEqualTo("FIELD_COMPLETED");
  }

  @Test
  void anAbortedSessionCannotBeCompleted() {
    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
    service.abort(inspectorId, inspectionId, session.getId(), "Structure unsafe");

    assertThatThrownBy(
            () ->
                service.complete(inspectorId, inspectionId, session.getId(), "Outcome after abort"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code())
                    .isEqualTo("SESSION_NOT_IN_PROGRESS"));
  }

  @Test
  void anotherInspectorCannotAbortThisSession() {
    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
    UUID otherInspectorId = createUser(UserRole.INSPECTOR, "other-inspector");

    assertThatThrownBy(() -> service.abort(otherInspectorId, inspectionId, session.getId(), "Wind"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error -> assertThat(((BusinessException) error).code()).isEqualTo("SESSION_NOT_FOUND"));
    assertThat(sessionStatus(session.getId())).isEqualTo("IN_PROGRESS");
  }

  @Test
  void listingSessionsDoesNotExposeAnotherInspectorsInspection() {
    service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
    UUID otherInspectorId = createUser(UserRole.INSPECTOR, "other-inspector");

    assertThat(service.listSessions(inspectorId, inspectionId)).hasSize(1);
    assertThatThrownBy(() -> service.listSessions(otherInspectorId, inspectionId))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("INSPECTION_NOT_FOUND"));
  }

  @Test
  void listingSessionsOfAnotherOrganizationSeesNothing() {
    service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
    UUID outsiderId = createUser(UserRole.INSPECTOR, "outsider");

    assertThatThrownBy(() -> service.listSessions(outsiderId, inspectionId))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("INSPECTION_NOT_FOUND"));
  }

  @Test
  void startNowBringsFuturePermitAndScheduleStartForwardWhileStrictStartRefusesEarlyStart() {
    Instant futureStart = Instant.now().plus(30, ChronoUnit.DAYS);
    jdbcTemplate.update(
        "UPDATE inspections SET planned_start_at = ?, planned_end_at = ? WHERE id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(2, ChronoUnit.HOURS)),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspection_flight_permits SET valid_from = ?, valid_to = ? WHERE inspection_id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(4, ChronoUnit.HOURS)),
        inspectionId);
    entityManager.clear();

    assertThatThrownBy(
            () -> service.start(inspectorId, inspectionId, "Confirmed bridge is accessible"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code())
                    .isEqualTo("FLIGHT_PERMIT_NOT_YET_VALID"));

    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible", true);

    assertThat(session.getStatus()).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
    entityManager.flush();
    Instant updatedPermitFrom =
        jdbcTemplate
            .queryForObject(
                "SELECT valid_from FROM inspection_flight_permits WHERE inspection_id = ?",
                Timestamp.class,
                inspectionId)
            .toInstant();
    assertThat(updatedPermitFrom).isBeforeOrEqualTo(Instant.now());
  }

  @Test
  void startNowStillRefusesUnapprovedPermit() {
    jdbcTemplate.update(
        "UPDATE inspection_flight_permits SET verification_status = 'PENDING_REVIEW' WHERE inspection_id = ?",
        inspectionId);
    entityManager.clear();

    assertThatThrownBy(
            () -> service.start(inspectorId, inspectionId, "Confirmed bridge is accessible", true))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code())
                    .isEqualTo("FLIGHT_PERMIT_PENDING_REVIEW"));
  }

  @Test
  void allowsEarlyStartByDefaultWhenPermitCoversNow() {
    Instant now = Instant.now();
    Instant futureStart = now.plus(2, ChronoUnit.DAYS);
    jdbcTemplate.update(
        "UPDATE inspections SET planned_start_at = ?, planned_end_at = ? WHERE id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(2, ChronoUnit.HOURS)),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspection_flight_permits SET valid_from = ?, valid_to = ? WHERE inspection_id = ?",
        Timestamp.from(now.minus(1, ChronoUnit.DAYS)),
        Timestamp.from(futureStart.plus(4, ChronoUnit.HOURS)),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE platform_operations_settings SET block_early_inspection_start = false");
    entityManager.clear();

    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");

    assertThat(session.getStatus()).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
  }

  @Test
  void blocksEarlyStartWhenAdminPolicyIsEnabledAndStillAllowsStartNow() {
    Instant now = Instant.now();
    Instant futureStart = now.plus(2, ChronoUnit.DAYS);
    jdbcTemplate.update(
        "UPDATE inspections SET planned_start_at = ?, planned_end_at = ? WHERE id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(2, ChronoUnit.HOURS)),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspection_flight_permits SET valid_from = ?, valid_to = ? WHERE inspection_id = ?",
        Timestamp.from(now.minus(1, ChronoUnit.DAYS)),
        Timestamp.from(futureStart.plus(4, ChronoUnit.HOURS)),
        inspectionId);
    int updated =
        jdbcTemplate.update(
            "UPDATE platform_operations_settings SET block_early_inspection_start = true");
    if (updated == 0) {
      jdbcTemplate.update(
          "INSERT INTO platform_operations_settings (id, assignment_acceptance_timeout_hours, service_request_lead_days, api_request_timeout_seconds, geofence_proximity_buffer_meters, pre_flight_validity_hours, block_early_inspection_start, updated_at) "
              + "VALUES (?, 24, 20, 120, 50, 2, true, ?)",
          UUID.randomUUID(),
          Timestamp.from(now));
    }
    entityManager.clear();

    assertThatThrownBy(
            () -> service.start(inspectorId, inspectionId, "Confirmed bridge is accessible"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("SCHEDULE_NOT_STARTED"));

    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible", true);
    assertThat(session.getStatus()).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
  }

  @Test
  void bringForwardPermitForActiveSessionShiftsFuturePermitStartIntoRange() {
    Instant futureStart = Instant.now().plus(5, ChronoUnit.DAYS);
    jdbcTemplate.update(
        "UPDATE inspections SET planned_start_at = ?, planned_end_at = ? WHERE id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(2, ChronoUnit.HOURS)),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspection_flight_permits SET valid_from = ?, valid_to = ? WHERE inspection_id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(4, ChronoUnit.HOURS)),
        inspectionId);
    entityManager.clear();

    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible", true);
    jdbcTemplate.update(
        "UPDATE inspections SET planned_start_at = ?, planned_end_at = ? WHERE id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(2, ChronoUnit.HOURS)),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspection_flight_permits SET valid_from = ?, valid_to = ? WHERE inspection_id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(4, ChronoUnit.HOURS)),
        inspectionId);
    entityManager.clear();

    var updated =
        service.bringForwardPermitForActiveSession(inspectorId, inspectionId, session.getId());
    entityManager.flush();

    assertThat(updated.getFlightPermitValidFrom()).isBeforeOrEqualTo(Instant.now());
    assertThat(updated.getPlannedStartAt()).isBeforeOrEqualTo(Instant.now());
  }

  @Test
  void startHonorsDemoClockOverrideWithinFuturePermitWindow() {
    Instant futureStart = Instant.now().plus(10, ChronoUnit.DAYS);
    jdbcTemplate.update(
        "UPDATE inspections SET planned_start_at = ?, planned_end_at = ? WHERE id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(2, ChronoUnit.HOURS)),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspection_flight_permits SET valid_from = ?, valid_to = ? WHERE inspection_id = ?",
        Timestamp.from(futureStart),
        Timestamp.from(futureStart.plus(4, ChronoUnit.HOURS)),
        inspectionId);
    entityManager.clear();

    DemoClock.setOverride(futureStart.plus(15, ChronoUnit.MINUTES));
    try {
      FieldSession session =
          service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
      assertThat(session.getStatus()).isEqualTo("IN_PROGRESS");
      assertThat(session.getStartedAt()).isEqualTo(futureStart.plus(15, ChronoUnit.MINUTES));
    } finally {
      DemoClock.clear();
    }
  }

  @Test
  void closingASessionOfAnotherInspectionIsRefused() {
    UUID sessionId = startSession("Confirmed bridge is accessible").getId();
    UUID unrelatedInspectionId = UUID.randomUUID();

    assertThatThrownBy(() -> service.abort(inspectorId, unrelatedInspectionId, sessionId, "Wind"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error -> assertThat(((BusinessException) error).code()).isEqualTo("SESSION_NOT_FOUND"));
    assertThat(sessionStatus(sessionId)).isEqualTo("IN_PROGRESS");
  }

  @Test
  void postFlightDetailsCanBeUpdatedWhileFieldCompletedUntilReportSubmissionOrPublication() {
    FieldSession session =
        service.start(inspectorId, inspectionId, "Confirmed bridge is accessible");
    FieldSession completed =
        service.complete(inspectorId, inspectionId, session.getId(), "Initial post-flight note");
    Instant originalEndedAt = completed.getEndedAt();

    List<ChecklistItemSnapshot> updatedSnapshot =
        List.of(
            new ChecklistItemSnapshot(
                "PO-01",
                "POST_FLIGHT_HARDWARE",
                "Aircraft landed cleanly",
                null,
                null,
                true,
                false,
                true));
    FieldSession updated =
        service.updatePostFlight(
            inspectorId,
            inspectionId,
            session.getId(),
            "Updated post-flight note",
            updatedSnapshot);

    assertThat(updated.getStatus()).isEqualTo("FIELD_COMPLETED");
    assertThat(updated.getEndedAt()).isEqualTo(originalEndedAt);
    assertThat(updated.getOutcomeNotes()).isEqualTo("Updated post-flight note");
    assertThat(updated.getPostFlightChecklistSnapshot()).hasSize(1);
    assertThat(updated.getPostFlightChecklistSnapshot().get(0).checked()).isTrue();

    jdbcTemplate.update(
        "INSERT INTO inspection_reports (id, inspection_id, version_no, status) VALUES (?, ?, 1, 'SUBMITTED')",
        UUID.randomUUID(),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspections SET status = 'UNDER_REVIEW' WHERE id = ?", inspectionId);

    assertThatThrownBy(
            () ->
                service.updatePostFlight(
                    inspectorId,
                    inspectionId,
                    session.getId(),
                    "Should fail when submitted",
                    updatedSnapshot))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).code()).isEqualTo("POST_FLIGHT_LOCKED"));
  }

  private FieldSession startSession(String preFlightNote) {
    return service.start(inspectorId, inspectionId, preFlightNote);
  }

  private void assertNoSessionStarted() {
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM field_sessions WHERE inspection_id = ?",
                Long.class,
                inspectionId))
        .isEqualTo(initialSessionCount);
  }

  private UUID createUser(UserRole role, String label) {
    User user =
        new User(label + "-" + UUID.randomUUID() + "@example.test", label, null, UserStatus.ACTIVE);
    user.addRole(role);
    return users.saveAndFlush(user).getId();
  }

  private UUID createReadyInspection() {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO inspections (id, owner_customer_id, asset_id, inspector_id, drone_id, status,
          partner_assignment, planned_start_at, planned_end_at)
        VALUES (?, ?, ?, ?, ?, 'SCHEDULED', TRUE, ?, ?)
        """,
        id,
        reviewerId,
        assetId,
        inspectorId,
        droneId,
        Timestamp.from(PLANNED_START),
        Timestamp.from(PLANNED_START.plus(2, ChronoUnit.HOURS)));
    jdbcTemplate.update(
        """
        INSERT INTO inspection_flight_permits
          (inspection_id, file_key, file_name, verification_status, valid_from, valid_to)
        VALUES (?, 'permits/test.pdf', 'test.pdf', 'APPROVED', ?, ?)
        """,
        id,
        Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)),
        Timestamp.from(PLANNED_START.plus(6, ChronoUnit.HOURS)));
    return id;
  }

  private String sessionStatus(UUID sessionId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM field_sessions WHERE id = ?", String.class, sessionId);
  }

  private String statusOfInspection() {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM inspections WHERE id = ?", String.class, inspectionId);
  }
}
