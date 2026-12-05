package com.smartdroneinspection.inspections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.assets.AssetTestFixture;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.repository.AssetCategoryRepository;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequest.ServiceRequestStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrenceStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.InspectorReliabilityEvent.EventType;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.repository.InspectorReliabilityEventRepository;
import com.smartdroneinspection.inspections.service.InspectionAssignmentTimeoutMonitor;
import com.smartdroneinspection.inspections.service.InspectionLifecycleMonitor;
import com.smartdroneinspection.users.domain.InspectorProfile;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.InspectorProfileRepository;
import com.smartdroneinspection.users.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class InspectionRecoveryFlowIntegrationTest {

  @Autowired WebApplicationContext webApplicationContext;
  @Autowired UserRepository users;
  @Autowired InspectorProfileRepository profiles;
  @Autowired AssetCategoryRepository categories;
  @Autowired AssetRepository assets;
  @Autowired DroneRepository drones;
  @Autowired InspectionRepository inspections;
  @Autowired FieldSessionRepository sessions;
  @Autowired InspectorReliabilityEventRepository reliabilityEvents;
  @Autowired InspectionLifecycleMonitor lifecycleMonitor;
  @Autowired InspectionAssignmentTimeoutMonitor assignmentTimeoutMonitor;
  @Autowired ServiceRequestRepository requests;
  @Autowired ServiceRequestQuoteRepository quotes;
  @Autowired ServiceRequestOccurrenceRepository occurrences;
  @Autowired JdbcTemplate jdbcTemplate;

  private final ObjectMapper objectMapper = new ObjectMapper();
  private MockMvc mockMvc;

  private UUID customerId;
  private UUID managerId;
  private UUID inspector1Id;
  private UUID inspector2Id;
  private UUID assetId;
  private UUID drone1Id;
  private UUID drone2Id;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();

    AssetTestFixture.Data fixture = new AssetTestFixture(categories, assets, users).create();
    customerId = fixture.clientId();
    managerId = createUser(UserRole.MANAGER, "recovery-mgr");
    inspector1Id = createPartnerInspector("recovery-insp1", "CLASS_B");
    inspector2Id = createPartnerInspector("recovery-insp2", "CLASS_B");

    assetId =
        assets
            .saveAndFlush(
                new Asset(
                    customerId,
                    fixture.categoryId(),
                    "AST-REC-" + UUID.randomUUID(),
                    "Recovery Bridge",
                    "Bridge",
                    "{\"label\":\"District 2\"}",
                    null,
                    null,
                    null,
                    customerId))
            .getId();
    drone1Id = createPartnerDrone(inspector1Id, "DRN-1", new BigDecimal("1.5"));
    drone2Id = createPartnerDrone(inspector2Id, "DRN-2", new BigDecimal("1.5"));
  }

  @Test
  void unacceptedAssignmentAtDefaultDeadlineReopensRequestAndFreesSchedule() {
    Instant start = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
    Instant end = start.plus(2, ChronoUnit.HOURS);
    UUID inspectionId = createInspection(inspector1Id, drone1Id, start, end, true);
    Inspection inspection = inspections.findById(inspectionId).orElseThrow();
    inspection.markPendingAcceptance();
    inspections.saveAndFlush(inspection);
    ServiceRequestOccurrence occurrence = createAssignedOccurrence(inspectionId, start, end);

    Instant deadline = inspection.getAssignmentRequestedAt().plus(24, ChronoUnit.HOURS);
    assignmentTimeoutMonitor.expireUnacceptedAssignments(deadline.minusSeconds(1));
    assertThat(occurrence.getStatus()).isEqualTo(OccurrenceStatus.ASSIGNED);
    assertThat(inspections.hasPlatformPartnerScheduleConflict(inspector1Id, drone1Id, start, end))
        .isTrue();

    assignmentTimeoutMonitor.expireUnacceptedAssignments(deadline);
    assertThat(inspection.getStatus()).isEqualTo(InspectionStatus.CANCELLED);
    assertThat(requests.findById(occurrence.getRequestId()).orElseThrow().getStatus())
        .isEqualTo(ServiceRequestStatus.CONTRACT_SIGNED);
    assertThat(occurrence.getStatus()).isEqualTo(OccurrenceStatus.PENDING_ASSIGNMENT);
    assertThat(occurrence.getInspectorId()).isNull();
    assertThat(occurrence.getDroneId()).isNull();
    assertThat(occurrence.getInspectionId()).isNull();
    assertThat(inspections.hasPlatformPartnerScheduleConflict(inspector1Id, drone1Id, start, end))
        .isFalse();
    assertThat(occurrences.hasScheduleConflict(inspector1Id, drone1Id, start, end)).isFalse();
  }

  @Test
  void declinedInspectionReleasesBothResourcesForAnotherContractDispatch() throws Exception {
    ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
    Instant start = LocalDate.now(zone).plusDays(2).atTime(8, 0).atZone(zone).toInstant();
    Instant end = start.plus(2, ChronoUnit.HOURS);
    UUID inspectionId = createInspection(inspector1Id, drone1Id, start, end, true);
    ServiceRequestOccurrence declined = createAssignedOccurrence(inspectionId, start, end);
    ServiceRequest otherRequest = createSignedRequest(start, end);
    ServiceRequestOccurrence next =
        occurrences.saveAndFlush(new ServiceRequestOccurrence(otherRequest.getId(), 1, start, end));

    assertThat(occurrences.hasScheduleConflict(inspector1Id, drone2Id, start, end)).isTrue();
    assertThat(occurrences.hasScheduleConflict(inspector2Id, drone1Id, start, end)).isTrue();

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/decline", inspectionId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Schedule conflict"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reassignmentRequired").value(true))
        .andExpect(jsonPath("$.data.declineReason").value("Schedule conflict"));

    assertThat(inspections.hasPlatformPartnerScheduleConflict(inspector1Id, drone1Id, start, end))
        .isFalse();
    assertThat(occurrences.hasScheduleConflict(inspector1Id, drone2Id, start, end)).isFalse();
    assertThat(occurrences.hasScheduleConflict(inspector2Id, drone1Id, start, end)).isFalse();
    assertThat(
            occurrences.hasScheduleConflictExcludingInspection(
                inspector1Id, drone1Id, start, end, UUID.randomUUID()))
        .isFalse();
    assertThat(occurrences.findAssignedWindowsInRangeExcludingInspection(start, end, null))
        .extracting(ServiceRequestOccurrence::getId)
        .doesNotContain(declined.getId());

    mockMvc
        .perform(
            post(
                    "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/assign",
                    otherRequest.getId(),
                    next.getId())
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "inspectorId",
                            inspector1Id,
                            "droneId",
                            drone1Id,
                            "plannedStartAt",
                            start.toString(),
                            "plannedEndAt",
                            end.toString()))))
        .andExpect(status().isOk());

    assertThat(next.getStatus()).isEqualTo(OccurrenceStatus.ASSIGNED);
    assertThat(next.getInspectorId()).isEqualTo(inspector1Id);
    assertThat(next.getDroneId()).isEqualTo(drone1Id);
    assertThat(occurrences.hasScheduleConflict(inspector1Id, drone1Id, start, end)).isTrue();
    assertThat(declined.getInspectionId()).isEqualTo(inspectionId);
  }

  private ServiceRequestOccurrence createAssignedOccurrence(
      UUID inspectionId, Instant start, Instant end) {
    ServiceRequest request = createSignedRequest(start, end);
    request.markAssigned();
    requests.saveAndFlush(request);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(request.getId(), 1, start, end);
    occurrence.assign(inspector1Id, drone1Id, inspectionId, managerId);
    return occurrences.saveAndFlush(occurrence);
  }

  private ServiceRequest createSignedRequest(Instant start, Instant end) {
    LocalDate requestedDate = start.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
    ServiceRequest request =
        new ServiceRequest(
            customerId,
            assetId,
            customerId,
            "Bridge inspection",
            requestedDate,
            requestedDate,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(10, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);
    request.claimByManager(managerId, Instant.now());
    request.markQuoted();
    requests.saveAndFlush(request);
    BigDecimal price = new BigDecimal("10000000");
    ServiceRequestQuote quote =
        quotes.saveAndFlush(
            new ServiceRequestQuote(
                request.getId(), "Bridge inspection", start, end, price, managerId));
    request.acceptQuote(quote, customerId);
    request.recordSignedContract("contracts/signed.pdf");
    request.initializeDepositTerms(BigDecimal.ZERO, price);
    return requests.saveAndFlush(request);
  }

  @Test
  void inspectorDeclineReleasesConflictSlotAndBlocksStartUntilReassigned() throws Exception {
    Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
    Instant end = start.plus(3, ChronoUnit.HOURS);
    UUID inspectionId = createInspection(inspector1Id, drone1Id, start, end, true);

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/decline", inspectionId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(Map.of("reason", "Equipment maintenance"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reassignmentRequired").value(true))
        .andExpect(jsonPath("$.data.declineReason").value("Equipment maintenance"));

    assertThat(
            reliabilityEvents.existsByInspectionIdAndInspectorIdAndEventType(
                inspectionId, inspector1Id, EventType.DECLINE))
        .isTrue();

    // Schedule slot for inspector1 is now freed
    assertThat(inspections.hasPlatformPartnerScheduleConflict(inspector1Id, drone1Id, start, end))
        .isFalse();

    // Declined inspector cannot start session
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/field-sessions", inspectionId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(Map.of("preFlightChecklistNote", "Check"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REASSIGNMENT_REQUIRED"));

    // Evaluate reassign candidates includes declineCount=1 for inspector1
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/reassign-candidates", inspectionId)
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data[?(@.inspectorId=='" + inspector1Id + "')].declineCount")
                .value(org.hamcrest.Matchers.hasItem(1)));

    // Manager reassigns to inspector2 -> clears reassignmentRequired and resets acceptance gate
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/assignment", inspectionId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "inspectorId",
                            inspector2Id.toString(),
                            "droneId",
                            drone2Id.toString()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inspectorId").value(inspector2Id.toString()))
        .andExpect(jsonPath("$.data.reassignmentRequired").value(false))
        .andExpect(jsonPath("$.data.assignmentStatus").value("PENDING_ACCEPTANCE"));

    // New inspector cannot start or upload permit until accepting the assignment
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/field-sessions", inspectionId)
                .with(principal(inspector2Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(Map.of("preFlightChecklistNote", "Check"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ASSIGNMENT_NOT_ACCEPTED"));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/accept", inspectionId)
                .with(principal(inspector2Id, "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.assignmentStatus").value("ACCEPTED"))
        .andExpect(jsonPath("$.data.assignmentAcceptedAt").isNotEmpty());
  }

  @Test
  void managerCancellationClosesWithdrawnAssignmentWithoutErasingReasons() throws Exception {
    Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
    UUID inspectionId =
        createInspection(inspector1Id, drone1Id, start, start.plusSeconds(3600), true);

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/workflow-state", inspectionId)
                .with(principal(inspector1Id, "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.canWithdrawAssignment").value(true));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/decline", inspectionId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Permit unavailable"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.data.reassignmentRequired").value(true));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/cancellation", inspectionId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Customer cancelled"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("CANCELLED"))
        .andExpect(jsonPath("$.data.reassignmentRequired").value(false))
        .andExpect(jsonPath("$.data.declinedByInspectorId").value(inspector1Id.toString()))
        .andExpect(jsonPath("$.data.declineReason").value("Permit unavailable"))
        .andExpect(jsonPath("$.data.cancellationReason").value("Customer cancelled"));
  }

  @Test
  void inspectorCannotWithdrawAfterStartedSessionWasAborted() throws Exception {
    Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
    UUID inspectionId =
        createInspection(inspector1Id, drone1Id, start, start.plusSeconds(3600), true);
    FieldSession session = new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now());
    session.abort("Weather", inspector1Id);
    sessions.saveAndFlush(session);

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/workflow-state", inspectionId)
                .with(principal(inspector1Id, "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.canWithdrawAssignment").value(false));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/decline", inspectionId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Permit unavailable"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ASSIGNMENT_FIELD_WORK_STARTED"));
  }

  @Test
  void startRejectsExpiredWindowAndInsufficientLicenseClass() throws Exception {
    Instant pastStart = Instant.now().minus(5, ChronoUnit.HOURS);
    Instant pastEnd = Instant.now().minus(2, ChronoUnit.HOURS);
    UUID expiredInspectionId = createInspection(inspector1Id, drone1Id, pastStart, pastEnd, true);

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/field-sessions", expiredInspectionId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(Map.of("preFlightChecklistNote", "Check"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_WINDOW_EXPIRED"));

    UUID classAInspector = createPartnerInspector("recovery-class-a", "CLASS_A");
    UUID heavyDroneId = createPartnerDrone(classAInspector, "DRN-HEAVY", new BigDecimal("3.5"));
    Instant futureStart = Instant.now().plus(1, ChronoUnit.DAYS);
    UUID heavyInspectionId =
        createInspection(
            classAInspector,
            heavyDroneId,
            futureStart,
            futureStart.plus(2, ChronoUnit.HOURS),
            true);

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/field-sessions", heavyInspectionId)
                .with(principal(classAInspector, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(Map.of("preFlightChecklistNote", "Check"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PILOT_LICENSE_CLASS_INSUFFICIENT"));
  }

  @Test
  void managerForceAbortsHungSessionAndMonitorRecordsOverdueAndHungOnce() throws Exception {
    Instant overdueStart = Instant.now().minus(4, ChronoUnit.HOURS);
    Instant overdueEnd = Instant.now().minus(2, ChronoUnit.HOURS);
    UUID overdueInspectionId =
        createInspection(inspector1Id, drone1Id, overdueStart, overdueEnd, true);

    // Run lifecycle monitor: detects overdue scheduled inspection once
    lifecycleMonitor.scanAndNotify();
    lifecycleMonitor.scanAndNotify();

    Inspection reloadedOverdue = inspections.findById(overdueInspectionId).orElseThrow();
    assertThat(reloadedOverdue.getOverdueNotifiedAt()).isNotNull();
    assertThat(
            reliabilityEvents.existsByInspectionIdAndInspectorIdAndEventType(
                overdueInspectionId, inspector1Id, EventType.NO_SHOW))
        .isTrue();

    // Active hung session
    Instant futureStart = Instant.now().plus(1, ChronoUnit.DAYS);
    UUID hungInspectionId =
        createInspection(
            inspector2Id, drone2Id, futureStart, futureStart.plus(2, ChronoUnit.HOURS), true);
    String startedBody =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/field-sessions", hungInspectionId)
                    .with(principal(inspector2Id, "INSPECTOR"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(Map.of("preFlightChecklistNote", "Ready"))))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID sessionId = UUID.fromString(objectMapper.readTree(startedBody).at("/data/id").asText());

    // Push planned_end_at into the past beyond hung threshold (4h)
    jdbcTemplate.update(
        "UPDATE inspections SET planned_start_at = ?, planned_end_at = ? WHERE id = ?",
        java.sql.Timestamp.from(Instant.now().minus(10, ChronoUnit.HOURS)),
        java.sql.Timestamp.from(Instant.now().minus(6, ChronoUnit.HOURS)),
        hungInspectionId);

    lifecycleMonitor.scanAndNotify();
    FieldSession hungSession = sessions.findById(sessionId).orElseThrow();
    assertThat(hungSession.getHungNotifiedAt()).isNotNull();

    // Customer, Admin, and Inspector cannot force-abort.
    for (String role : new String[] {"CUSTOMER", "ADMIN", "INSPECTOR"}) {
      UUID actorId =
          switch (role) {
            case "CUSTOMER" -> customerId;
            case "ADMIN" -> createUser(UserRole.ADMIN, "recovery-admin");
            default -> inspector2Id;
          };
      mockMvc
          .perform(
              post(
                      "/api/v1/inspections/{id}/field-sessions/{sid}/force-abort",
                      hungInspectionId,
                      sessionId)
                  .with(principal(actorId, role))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(objectMapper.writeValueAsString(Map.of("reason", "Hung too long"))))
          .andExpect(status().isForbidden());
    }

    // Manager force-aborts -> returns inspection to SCHEDULED
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/field-sessions/{sid}/force-abort",
                    hungInspectionId,
                    sessionId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Hung too long"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ABORTED"));

    assertThat(inspections.findById(hungInspectionId).orElseThrow().getStatus().name())
        .isEqualTo("SCHEDULED");
    assertThat(
            reliabilityEvents.existsByInspectionIdAndInspectorIdAndEventType(
                hungInspectionId, inspector2Id, EventType.FORCE_ABORT))
        .isTrue();

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/reassign-candidates", hungInspectionId)
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data[?(@.inspectorId=='" + inspector2Id + "')].abortCount")
                .value(org.hamcrest.Matchers.hasItem(1)));
  }

  @Test
  void inspectorAbortRecordsAuditEventWithoutPenalizingCandidateAbortCount() throws Exception {
    Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
    UUID inspectionId =
        createInspection(inspector1Id, drone1Id, start, start.plus(2, ChronoUnit.HOURS), true);
    String startedBody =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/field-sessions", inspectionId)
                    .with(principal(inspector1Id, "INSPECTOR"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of("preFlightChecklistNote", "Pre-flight verified"))))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID sessionId = UUID.fromString(objectMapper.readTree(startedBody).at("/data/id").asText());

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/field-sessions/{sid}/abort", inspectionId, sessionId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("reason", "Sudden adverse weather / high wind"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ABORTED"));

    assertThat(
            reliabilityEvents.existsByInspectionIdAndInspectorIdAndEventType(
                inspectionId, inspector1Id, EventType.ABORT))
        .isTrue();

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/reassign-candidates", inspectionId)
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data[?(@.inspectorId=='" + inspector1Id + "')].abortCount")
                .value(org.hamcrest.Matchers.hasItem(0)));
  }

  @Test
  void rescheduleAndReassignRejectScheduleConflictsAndCancelSavesReason() throws Exception {
    Instant slotAStart = Instant.now().plus(3, ChronoUnit.DAYS);
    Instant slotAEnd = slotAStart.plus(3, ChronoUnit.HOURS);
    Instant slotBStart = Instant.now().plus(5, ChronoUnit.DAYS);
    Instant slotBEnd = slotBStart.plus(3, ChronoUnit.HOURS);

    UUID inspA = createInspection(inspector1Id, drone1Id, slotAStart, slotAEnd, true);
    UUID inspB = createInspection(inspector2Id, drone2Id, slotBStart, slotBEnd, true);

    // Reassign inspB to inspector1 in slotB -> ok, then reschedule inspB into slotA -> conflict!
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/schedule", inspA)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt",
                            slotAStart.plus(1, ChronoUnit.HOURS).toString(),
                            "plannedEndAt",
                            slotAEnd.plus(1, ChronoUnit.HOURS).toString()))))
        .andExpect(status().isOk());

    // Reassign inspB to inspector1 during slotB works, then try overlapping slotA
    UUID inspC = createInspection(inspector1Id, drone1Id, slotBStart, slotBEnd, true);
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/schedule", inspC)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt",
                            slotAStart.plus(1, ChronoUnit.HOURS).toString(),
                            "plannedEndAt",
                            slotAEnd.plus(1, ChronoUnit.HOURS).toString()))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/assignment", inspB)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "inspectorId",
                            inspector1Id.toString(),
                            "droneId",
                            drone1Id.toString()))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/cancellation", inspC)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Customer postponed"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("CANCELLED"))
        .andExpect(jsonPath("$.data.cancellationReason").value("Customer postponed"));
  }

  @Test
  void sameInspectorDroneSwapPreservesAcceptedAndMonitorFlagsAbortedOverdueWithoutNoShow()
      throws Exception {
    UUID backupDroneId = createPartnerDrone(inspector1Id, "DRN-BAK", new BigDecimal("1.5"));
    Instant futureStart = Instant.now().plus(2, ChronoUnit.DAYS);
    UUID activeInspectionId =
        createInspection(
            inspector1Id, drone1Id, futureStart, futureStart.plus(2, ChronoUnit.HOURS), true);
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/accept", activeInspectionId)
                .with(principal(inspector1Id, "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.assignmentStatus").value("ACCEPTED"));

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/assignment", activeInspectionId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "inspectorId",
                            inspector1Id.toString(),
                            "droneId",
                            backupDroneId.toString()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.droneId").value(backupDroneId.toString()))
        .andExpect(jsonPath("$.data.assignmentStatus").value("ACCEPTED"))
        .andExpect(jsonPath("$.data.flightPermitVerificationStatus").value("PENDING_REVIEW"));

    Instant pastStart = Instant.now().minus(4, ChronoUnit.HOURS);
    Instant pastEnd = Instant.now().minus(2, ChronoUnit.HOURS);
    UUID abortedOverdueId = createInspection(inspector1Id, drone1Id, pastStart, pastEnd, true);
    FieldSession aborted = new FieldSession(abortedOverdueId, FieldSession.IN_PROGRESS, pastStart);
    aborted.abort("Motor fault", inspector1Id);
    sessions.saveAndFlush(aborted);

    lifecycleMonitor.scanAndNotify();

    Inspection refreshed = inspections.findById(abortedOverdueId).orElseThrow();
    assertThat(refreshed.getOverdueNotifiedAt()).isNotNull();
    assertThat(
            reliabilityEvents.existsByInspectionIdAndInspectorIdAndEventType(
                abortedOverdueId, inspector1Id, EventType.NO_SHOW))
        .isFalse();
  }

  @Test
  void fieldCompletedAfterSecondSessionAbortAllowsRescheduleReassignContinueAndCancel()
      throws Exception {
    UUID backupDroneId = createPartnerDrone(inspector2Id, "DRN-REC2", new BigDecimal("2.5"));
    Instant initialStart = Instant.now().plus(1, ChronoUnit.DAYS);
    Instant initialEnd = initialStart.plus(2, ChronoUnit.HOURS);
    UUID inspectionId = createInspection(inspector1Id, drone1Id, initialStart, initialEnd, true);

    Inspection inspection = inspections.findById(inspectionId).orElseThrow();
    inspection.acceptAssignment(inspector1Id);
    inspection.moveTo(InspectionStatus.FIELD_COMPLETED);
    inspections.saveAndFlush(inspection);

    FieldSession session1 =
        new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now().minusSeconds(600));
    session1.complete("Flight 1 completed roof scan");
    sessions.saveAndFlush(session1);

    FieldSession session2 =
        new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now().minusSeconds(60));
    session2.abort("Battery fault on flight 2", inspector1Id);
    sessions.saveAndFlush(session2);

    Instant nextStart = Instant.now().plus(2, ChronoUnit.DAYS);
    Instant nextEnd = nextStart.plus(3, ChronoUnit.HOURS);
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/schedule", inspectionId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt",
                            nextStart.toString(),
                            "plannedEndAt",
                            nextEnd.toString()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("FIELD_COMPLETED"));

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/assignment", inspectionId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "inspectorId",
                            inspector2Id.toString(),
                            "droneId",
                            backupDroneId.toString()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("FIELD_COMPLETED"))
        .andExpect(jsonPath("$.data.inspectorId").value(inspector2Id.toString()))
        .andExpect(jsonPath("$.data.assignmentStatus").value("PENDING_ACCEPTANCE"));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/accept", inspectionId)
                .with(principal(inspector2Id, "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("FIELD_COMPLETED"))
        .andExpect(jsonPath("$.data.assignmentStatus").value("ACCEPTED"));

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/field-sessions", inspectionId)
                .with(principal(inspector2Id, "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(2))
        .andExpect(jsonPath("$.data[0].status").value("FIELD_COMPLETED"))
        .andExpect(jsonPath("$.data[1].status").value("ABORTED"));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/cancellation", inspectionId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("reason", "Stopped after partial flight failure"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("CANCELLED"));
  }

  @Test
  void scheduleAvailabilityListsInspectorsAndActiveBusyWindowsExcludingSelfDeclinedAndCancelled()
      throws Exception {
    Instant baseDay = Instant.now().plus(4, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS);
    UUID targetId =
        createInspection(
            inspector1Id,
            drone1Id,
            baseDay.plus(9, ChronoUnit.HOURS),
            baseDay.plus(11, ChronoUnit.HOURS),
            true);
    UUID insp1BusyId =
        createInspection(
            inspector1Id,
            drone1Id,
            baseDay.plus(13, ChronoUnit.HOURS),
            baseDay.plus(15, ChronoUnit.HOURS),
            true);
    UUID insp2BusyId =
        createInspection(
            inspector2Id,
            drone2Id,
            baseDay.plus(8, ChronoUnit.HOURS),
            baseDay.plus(10, ChronoUnit.HOURS),
            true);
    UUID declinedId =
        createInspection(
            inspector1Id,
            drone1Id,
            baseDay.plus(16, ChronoUnit.HOURS),
            baseDay.plus(18, ChronoUnit.HOURS),
            true);
    Inspection declined = inspections.findById(declinedId).orElseThrow();
    declined.decline(inspector1Id, "Busy");
    inspections.saveAndFlush(declined);

    UUID cancelledId =
        createInspection(
            inspector1Id,
            drone1Id,
            baseDay.plus(18, ChronoUnit.HOURS),
            baseDay.plus(20, ChronoUnit.HOURS),
            true);
    Inspection cancelled = inspections.findById(cancelledId).orElseThrow();
    cancelled.cancel("Cancelled");
    inspections.saveAndFlush(cancelled);

    Instant from = baseDay.minus(1, ChronoUnit.DAYS);
    Instant to = baseDay.plus(7, ChronoUnit.DAYS);

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/schedule-availability", targetId)
                .param("from", from.toString())
                .param("to", to.toString())
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inspectionId").value(targetId.toString()))
        .andExpect(jsonPath("$.data.currentInspectorId").value(inspector1Id.toString()))
        .andExpect(jsonPath("$.data.inspectors[0].inspectorId").value(inspector1Id.toString()))
        .andExpect(jsonPath("$.data.inspectors[0].current").value(true))
        .andExpect(
            jsonPath(
                    "$.data.inspectors[?(@.inspectorId=='%s')].busySlots[?(@.inspectionId=='%s')]"
                        .formatted(inspector1Id, insp1BusyId))
                .exists())
        .andExpect(
            jsonPath(
                    "$.data.inspectors[?(@.inspectorId=='%s')].busySlots[?(@.inspectionId=='%s')]"
                        .formatted(inspector1Id, targetId))
                .doesNotExist())
        .andExpect(
            jsonPath(
                    "$.data.inspectors[?(@.inspectorId=='%s')].busySlots[?(@.inspectionId=='%s')]"
                        .formatted(inspector1Id, declinedId))
                .doesNotExist())
        .andExpect(
            jsonPath(
                    "$.data.inspectors[?(@.inspectorId=='%s')].busySlots[?(@.inspectionId=='%s')]"
                        .formatted(inspector1Id, cancelledId))
                .doesNotExist())
        .andExpect(
            jsonPath(
                    "$.data.inspectors[?(@.inspectorId=='%s')].busySlots[?(@.inspectionId=='%s')]"
                        .formatted(inspector2Id, insp2BusyId))
                .exists());

    for (String role : new String[] {"CUSTOMER", "INSPECTOR", "ADMIN"}) {
      UUID actorId =
          switch (role) {
            case "CUSTOMER" -> customerId;
            case "INSPECTOR" -> inspector1Id;
            default -> createUser(UserRole.ADMIN, "avail-admin");
          };
      mockMvc
          .perform(
              get("/api/v1/inspections/{id}/schedule-availability", targetId)
                  .with(principal(actorId, role)))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void unifiedDispatchUpdatesExpiredWindowAndSwitchesCrewAtomicallyInOneRequest() throws Exception {
    UUID expiredId =
        createInspection(
            inspector1Id,
            drone1Id,
            Instant.now().minus(5, ChronoUnit.HOURS),
            Instant.now().minus(2, ChronoUnit.HOURS),
            true);

    Instant newStart = Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
    Instant newEnd = newStart.plus(3, ChronoUnit.HOURS);

    // Block inspector1 in the new window so only inspector2 + drone2 are free in newStart..newEnd
    createInspection(inspector1Id, drone1Id, newStart, newEnd, true);

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/reassign-candidates", expiredId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt", newStart.toString(),
                            "plannedEndAt", newEnd.toString()))))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath(
                    "$['data'][?(@.inspectorId=='%s' && @.droneId=='%s')].eligibility"
                        .formatted(inspector2Id, drone2Id))
                .value("PASS"));

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/dispatch", expiredId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt", newStart.toString(),
                            "plannedEndAt", newEnd.toString(),
                            "inspectorId", inspector2Id.toString(),
                            "droneId", drone2Id.toString()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inspectorId").value(inspector2Id.toString()))
        .andExpect(jsonPath("$.data.droneId").value(drone2Id.toString()))
        .andExpect(jsonPath("$.data.assignmentStatus").value("PENDING_ACCEPTANCE"));
  }

  @Test
  void dispatchAfterDeclineRedispatchesSameCrewOrRejectsUnchangedNoOp() throws Exception {
    Instant start = Instant.now().plus(6, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
    Instant end = start.plus(2, ChronoUnit.HOURS);
    UUID declinedId = createInspection(inspector1Id, drone1Id, start, end, true);

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/decline", declinedId)
                .with(principal(inspector1Id, "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("reason", "Schedule conflict"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.assignmentStatus").value("DECLINED"))
        .andExpect(jsonPath("$.data.reassignmentRequired").value(true));

    // Keeping the exact same window with no crew selection is rejected rather than returning a
    // no-op 200.
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/dispatch", declinedId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt", start.toString(),
                            "plannedEndAt", end.toString()))))
        .andExpect(status().isBadRequest());

    // Re-selecting the same declined inspector+drone on a conflicting window returns 409 Conflict.
    createInspection(inspector1Id, drone1Id, start, end, true);
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/dispatch", declinedId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt", start.toString(),
                            "plannedEndAt", end.toString(),
                            "inspectorId", inspector1Id.toString(),
                            "droneId", drone1Id.toString()))))
        .andExpect(status().isConflict());

    // Re-selecting the same declined inspector+drone on a free window resets DECLINED to
    // PENDING_ACCEPTANCE.
    Instant rescheduledStart = start.plus(1, ChronoUnit.DAYS);
    Instant rescheduledEnd = rescheduledStart.plus(2, ChronoUnit.HOURS);
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/dispatch", declinedId)
                .with(principal(managerId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plannedStartAt", rescheduledStart.toString(),
                            "plannedEndAt", rescheduledEnd.toString(),
                            "inspectorId", inspector1Id.toString(),
                            "droneId", drone1Id.toString()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inspectorId").value(inspector1Id.toString()))
        .andExpect(jsonPath("$.data.droneId").value(drone1Id.toString()))
        .andExpect(jsonPath("$.data.assignmentStatus").value("PENDING_ACCEPTANCE"))
        .andExpect(jsonPath("$.data.reassignmentRequired").value(false))
        .andExpect(jsonPath("$.data.declineReason").isEmpty());
  }

  private UUID createUser(UserRole role, String label) {
    User user =
        new User(label + "-" + UUID.randomUUID() + "@test.org", label, null, UserStatus.ACTIVE);
    user.addRole(role);
    return users.saveAndFlush(user).getId();
  }

  private UUID createPartnerInspector(String label, String licenseClass) {
    UUID id = createUser(UserRole.INSPECTOR, label);
    InspectorProfile profile = new InspectorProfile(id);
    profile.updatePilotLicense(
        "LIC-" + UUID.randomUUID().toString().substring(0, 6),
        licenseClass,
        Instant.now().plus(180, ChronoUnit.DAYS),
        "licenses/test.pdf");
    profiles.saveAndFlush(profile);
    return id;
  }

  private UUID createPartnerDrone(UUID ownerInspectorId, String serialPrefix, BigDecimal mtowKg) {
    String model =
        mtowKg.compareTo(new BigDecimal("2.0")) >= 0 ? "Matrice 350 RTK" : "Mavic 3 Enterprise";
    Drone drone =
        Drone.createInspectorOwned(
            ownerInspectorId,
            serialPrefix + "-" + UUID.randomUUID(),
            model,
            "DJI",
            "REG-" + serialPrefix,
            "registrations/test.pdf",
            Instant.now().plus(180, ChronoUnit.DAYS));
    return drones.saveAndFlush(drone).getId();
  }

  private UUID createInspection(
      UUID inspectorId, UUID droneId, Instant start, Instant end, boolean partner) {
    Inspection inspection = new Inspection(customerId, assetId, inspectorId, droneId, start, end);
    if (partner) {
      inspection.markPartnerAssignment();
    }
    inspection.recordFlightPermit("permits/permit.pdf", "permit.pdf", Instant.now());
    return inspections.saveAndFlush(inspection).getId();
  }

  private static RequestPostProcessor principal(UUID subjectId, String role) {
    return jwt()
        .jwt(token -> token.subject(subjectId.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }
}
