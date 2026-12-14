package com.smartdroneinspection.inspections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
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

/** MF2-09 to MF2-12 field-session HTTP behavior and attribution. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class InspectionFieldSessionApiIntegrationTest {

  private static final Instant PLANNED_START = Instant.now().plus(1, ChronoUnit.DAYS);

  @Autowired WebApplicationContext webApplicationContext;
  @Autowired UserRepository users;
  @Autowired AssetRepository assets;
  @Autowired AssetCategoryRepository categories;
  @Autowired DroneRepository drones;
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired EntityManager entityManager;

  MockMvc mockMvc;
  UUID ownerCustomerId;
  UUID inspectorId;
  UUID reviewerId;
  UUID assetId;
  UUID droneId;
  UUID inspectionId;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();

    AssetTestFixture.Data fixture = new AssetTestFixture(categories, assets, users).create();
    ownerCustomerId = fixture.clientId();
    reviewerId = ownerCustomerId;
    inspectorId = createUser(UserRole.INSPECTOR, "inspector");
    jdbcTemplate.update(
        "INSERT INTO inspector_profiles (user_id, pilot_license_number, pilot_license_class, pilot_license_expires_at, pilot_license_file_key) VALUES (?, ?, ?, ?, ?)",
        inspectorId,
        "LIC-SESSION-01",
        "CLASS_B",
        Timestamp.from(Instant.now().plus(365, ChronoUnit.DAYS)),
        "licenses/pilot.pdf");

    assetId =
        assets
            .saveAndFlush(
                new Asset(
                    ownerCustomerId,
                    fixture.categoryId(),
                    "ASSET-SESSION-API-" + UUID.randomUUID(),
                    "Session API asset",
                    null,
                    "Inspection location",
                    null,
                    null,
                    null,
                    reviewerId))
            .getId();
    droneId =
        drones
            .saveAndFlush(
                new Drone(
                    ownerCustomerId,
                    "READY-DRONE-" + UUID.randomUUID(),
                    "Mavic 3",
                    "DJI",
                    "{\"mtowKg\":1.05}",
                    com.smartdroneinspection.assets.domain.enums.DroneServiceability.ACTIVE,
                    null,
                    "REG-SESSION-01",
                    "drones/registration.pdf",
                    Instant.now().plus(365, ChronoUnit.DAYS)))
            .getId();
    inspectionId = createReadyInspection();
  }

  @Test
  void theAssignedInspectorStartsASessionThroughTheApi() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions", inspectionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json(Map.of("preFlightChecklistNote", "Drone identified; bridge accessible"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.data.inspectionId").value(inspectionId.toString()))
        .andExpect(jsonPath("$.data.inspectorUserId").doesNotExist())
        .andExpect(jsonPath("$.data.droneId").doesNotExist())
        .andExpect(jsonPath("$.data.startedAt").exists())
        .andExpect(jsonPath("$.data.flights[0].flightNumber").value(1))
        .andExpect(jsonPath("$.data.flights[0].flightLabel").value("Flight #1"));

    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT pre_flight_checklist_note FROM field_sessions WHERE inspection_id = ?",
                String.class,
                inspectionId))
        .isEqualTo("Drone identified; bridge accessible");
  }

  @Test
  void theAssignedInspectorListsTheirSessionsForAnInspection() throws Exception {
    startSession();

    mockMvc
        .perform(get("/api/v1/inspections/{i}/field-sessions", inspectionId).with(inspector()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].status").value("IN_PROGRESS"))
        .andExpect(
            jsonPath("$.data[0].preFlightChecklistNote")
                .value("Drone identified; bridge accessible"));
  }

  @Test
  void theManagerCanListSessions() throws Exception {
    startSession();

    mockMvc
        .perform(get("/api/v1/inspections/{i}/field-sessions", inspectionId).with(orgAdmin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].status").value("IN_PROGRESS"));
  }

  @Test
  void anAbortRecordsItsOwnReasonThroughTheApi() throws Exception {
    UUID sessionId = startSession();

    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/abort", inspectionId, sessionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("reason", "Structure found unsafe on site"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ABORTED"))
        .andExpect(jsonPath("$.data.abortReason").value("Structure found unsafe on site"));

    assertThat(statusOfInspection()).isEqualTo("SCHEDULED");
  }

  @Test
  void theOrganizationAdminCannotCompleteASession() throws Exception {
    UUID sessionId = startSession();

    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/completion", inspectionId, sessionId)
                .with(orgAdmin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "Session completed"))))
        .andExpect(status().isForbidden());

    assertThat(sessionStatus(sessionId)).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
  }

  @Test
  void theAssignedInspectorCompletesTheSessionAndReturnsTheInspectionToMf3() throws Exception {
    UUID sessionId = startSession();

    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/completion", inspectionId, sessionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "East face not accessible; photos recorded"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("FIELD_COMPLETED"))
        .andExpect(jsonPath("$.data.endedAt").exists())
        .andExpect(
            jsonPath("$.data.outcomeNotes").value("East face not accessible; photos recorded"));

    assertThat(statusOfInspection()).isEqualTo("FIELD_COMPLETED");
    assertThat(sessionStatus(sessionId)).isEqualTo("FIELD_COMPLETED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM field_sessions WHERE inspection_id = ?",
                Long.class,
                inspectionId))
        .isEqualTo(1L);
  }

  @Test
  void anotherInspectorCannotCompleteThisSession() throws Exception {
    UUID sessionId = startSession();
    UUID otherInspectorId = createUser(UserRole.INSPECTOR, "other-completer");

    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/completion", inspectionId, sessionId)
                .with(inspector(otherInspectorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "Session completed"))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("INSPECTION_NOT_FOUND"));

    assertThat(sessionStatus(sessionId)).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
  }

  @Test
  void completionRequiresOutcomeNotesAndLeavesTheSessionOpenOnRefusal() throws Exception {
    UUID sessionId = startSession();

    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/completion", inspectionId, sessionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "  "))))
        .andExpect(status().isBadRequest());

    assertThat(sessionStatus(sessionId)).isEqualTo("IN_PROGRESS");
    assertThat(statusOfInspection()).isEqualTo("IN_PROGRESS");
  }

  @Test
  void theAssignedInspectorCanUpdatePostFlightUntilReportIsSubmitted() throws Exception {
    UUID sessionId = startSession();
    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/completion", inspectionId, sessionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "Initial note"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/inspections/{i}/field-sessions/{s}/post-flight", inspectionId, sessionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json(
                        Map.of(
                            "outcomeNotes",
                            "Updated post-flight note",
                            "postFlightChecklistSnapshot",
                            List.of(
                                Map.of(
                                    "code",
                                    "PO-01",
                                    "category",
                                    "POST_FLIGHT_HARDWARE",
                                    "label",
                                    "Aircraft landed cleanly",
                                    "safetyCritical",
                                    true,
                                    "required",
                                    false,
                                    "checked",
                                    true))))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("FIELD_COMPLETED"))
        .andExpect(jsonPath("$.data.outcomeNotes").value("Updated post-flight note"))
        .andExpect(jsonPath("$.data.postFlightChecklistSnapshot[0].code").value("PO-01"))
        .andExpect(jsonPath("$.data.postFlightChecklistSnapshot[0].checked").value(true));

    UUID otherInspectorId = createUser(UserRole.INSPECTOR, "other-post-flight-editor");
    mockMvc
        .perform(
            put("/api/v1/inspections/{i}/field-sessions/{s}/post-flight", inspectionId, sessionId)
                .with(inspector(otherInspectorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "Unauthorized edit"))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("INSPECTION_NOT_FOUND"));

    mockMvc
        .perform(
            put("/api/v1/inspections/{i}/field-sessions/{s}/post-flight", inspectionId, sessionId)
                .with(orgAdmin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "Forbidden role edit"))))
        .andExpect(status().isForbidden());

    jdbcTemplate.update(
        "INSERT INTO inspection_reports (id, inspection_id, version_no, status) VALUES (?, ?, 1, 'SUBMITTED')",
        UUID.randomUUID(),
        inspectionId);
    jdbcTemplate.update(
        "UPDATE inspections SET status = 'UNDER_REVIEW' WHERE id = ?", inspectionId);

    mockMvc
        .perform(
            put("/api/v1/inspections/{i}/field-sessions/{s}/post-flight", inspectionId, sessionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("outcomeNotes", "Locked after submit"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("POST_FLIGHT_LOCKED"));
  }

  @Test
  void aBlankPreFlightNoteIsRefused() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions", inspectionId)
                .with(inspector())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("preFlightChecklistNote", "   "))))
        .andExpect(status().isBadRequest());

    assertThat(sessionCount()).isZero();
  }

  @Test
  void anOrganizationAdminCannotStartOrCloseASession() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions", inspectionId)
                .with(orgAdmin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("preFlightChecklistNote", "Paperwork is fine"))))
        .andExpect(status().isForbidden());

    UUID sessionId = startSession();
    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/abort", inspectionId, sessionId)
                .with(orgAdmin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("reason", "Wind"))))
        .andExpect(status().isForbidden());

    assertThat(sessionStatus(sessionId)).isEqualTo("IN_PROGRESS");
  }

  @Test
  void anotherInspectorCannotAbortThisSession() throws Exception {
    UUID sessionId = startSession();
    UUID otherInspectorId = createUser(UserRole.INSPECTOR, "other-inspector");

    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions/{s}/abort", inspectionId, sessionId)
                .with(inspector(otherInspectorId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("reason", "Wind"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));

    assertThat(sessionStatus(sessionId)).isEqualTo("IN_PROGRESS");
  }

  @Test
  void anInspectorFromAnotherOrganizationSeesNoSession() throws Exception {
    UUID scopedOutsiderId = createUser(UserRole.INSPECTOR, "scoped-outsider");

    mockMvc
        .perform(
            post("/api/v1/inspections/{i}/field-sessions", inspectionId)
                .with(inspector(scopedOutsiderId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("preFlightChecklistNote", "Ready to fly"))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("INSPECTION_NOT_FOUND"));

    mockMvc
        .perform(
            get("/api/v1/inspections/{i}/field-sessions", inspectionId)
                .with(inspector(scopedOutsiderId)))
        .andExpect(status().isNotFound());

    assertThat(sessionCount()).isZero();
  }

  @Test
  void deleteFlightSucceedsWhenSessionEagerlyLoadedFlightsFromPersistence() throws Exception {
    UUID sessionId = startSession();
    String createdBody =
        mockMvc
            .perform(
                post("/api/v1/inspections/{i}/field-sessions/{s}/flights", inspectionId, sessionId)
                    .with(inspector())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json(Map.of("flightLabel", "Flight 2"))))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID flightId =
        UUID.fromString(new ObjectMapper().readTree(createdBody).at("/data/id").asText());

    entityManager.flush();
    entityManager.clear();

    mockMvc
        .perform(
            delete(
                    "/api/v1/inspections/{i}/field-sessions/{s}/flights/{f}",
                    inspectionId,
                    sessionId,
                    flightId)
                .with(inspector()))
        .andExpect(status().isNoContent());

    Long remainingCount =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM field_session_flights WHERE id = ?", Long.class, flightId);
    assertThat(remainingCount).isZero();
  }

  @Test
  void anUnauthenticatedCallerIsRefused() throws Exception {
    mockMvc
        .perform(post("/api/v1/inspections/{i}/field-sessions", inspectionId))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/v1/inspections/{i}/field-sessions", inspectionId))
        .andExpect(status().isUnauthorized());
  }

  private UUID startSession() throws Exception {
    return startSession(inspector());
  }

  private UUID startSession(RequestPostProcessor principal) throws Exception {
    String body =
        mockMvc
            .perform(
                post("/api/v1/inspections/{i}/field-sessions", inspectionId)
                    .with(principal)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json(
                            Map.of(
                                "preFlightChecklistNote", "Drone identified; bridge accessible"))))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return UUID.fromString(new ObjectMapper().readTree(body).at("/data/id").asText());
  }

  private static String json(Map<String, Object> fields) throws Exception {
    return new ObjectMapper().writeValueAsString(fields);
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
        "INSERT INTO inspections (id, owner_customer_id, asset_id, inspector_id, drone_id, status, planned_start_at, planned_end_at) "
            + "VALUES (?, ?, ?, ?, ?, 'SCHEDULED', ?, ?)",
        id,
        ownerCustomerId,
        assetId,
        inspectorId,
        droneId,
        Timestamp.from(PLANNED_START),
        Timestamp.from(PLANNED_START.plus(2, ChronoUnit.HOURS)));
    jdbcTemplate.update(
        "INSERT INTO inspection_flight_permits (inspection_id, file_key, file_name, verification_status, valid_from, valid_to) "
            + "VALUES (?, 'permits/test.pdf', 'test.pdf', 'APPROVED', ?, ?)",
        id,
        Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)),
        Timestamp.from(PLANNED_START.plus(6, ChronoUnit.HOURS)));
    return id;
  }

  private long sessionCount() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM field_sessions WHERE inspection_id = ?", Long.class, inspectionId);
  }

  private String sessionStatus(UUID sessionId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM field_sessions WHERE id = ?", String.class, sessionId);
  }

  private String statusOfInspection() {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM inspections WHERE id = ?", String.class, inspectionId);
  }

  private RequestPostProcessor inspector() {
    return inspector(inspectorId);
  }

  private RequestPostProcessor inspector(UUID subject) {
    return jwt()
        .jwt(token -> token.subject(subject.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_INSPECTOR"));
  }

  private RequestPostProcessor orgAdmin() {
    return jwt()
        .jwt(token -> token.subject(reviewerId.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
  }
}
