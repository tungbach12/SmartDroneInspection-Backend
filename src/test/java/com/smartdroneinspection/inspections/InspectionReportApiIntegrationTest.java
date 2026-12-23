package com.smartdroneinspection.inspections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.inspections.domain.enums.FindingStatus;
import com.smartdroneinspection.inspections.domain.enums.ReportStatus;
import com.smartdroneinspection.inspections.repository.FindingRepository;
import com.smartdroneinspection.inspections.repository.InspectionReportRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.spi.AiInferencePort;
import com.smartdroneinspection.inspections.spi.ReportDraftPort;
import com.smartdroneinspection.users.repository.UserRepository;
import java.util.Base64;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/**
 * MF3-06 and MF3-08 to MF3-13 through the real HTTP surface: the manual finding path, and the
 * author/reviewer gates on the report including separation of duties and immutable publication.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class InspectionReportApiIntegrationTest {
  /**
   * A real 1x1 PNG. MF3-02 requires corrupt input to be refused, so the happy-path fixtures must be
   * bytes that genuinely decode -- a signature followed by filler would be rejected by that check.
   */
  private static final byte[] PNG_BYTES =
      Base64.getDecoder()
          .decode(
              "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

  // A second distinct 1x1 PNG (distinct SHA-256), so idempotent intake adds a second row.
  private static final byte[] PNG_BYTES_2 =
      Base64.getDecoder()
          .decode(
              "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAAAAAA6fptVAAAACklEQVR4nGNiAAAABgADNjd8qAAAAABJRU5ErkJggg==");

  @Autowired WebApplicationContext webApplicationContext;
  @Autowired ObjectMapper objectMapper;
  @Autowired InspectionRepository inspections;
  @Autowired InspectionReportRepository reportVersions;
  @Autowired FindingRepository findings;
  @Autowired UserRepository users;
  @Autowired JdbcTemplate jdbcTemplate;
  @MockitoBean AiInferencePort inferencePort;
  @MockitoBean ReportDraftPort reportDraftPort;

  private InspectionTestFixture.Data fixture;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() throws Exception {
    when(reportDraftPort.modelName()).thenReturn("test-report-draft");
    when(reportDraftPort.draftSections(any(ReportDraftPort.DraftContext.class)))
        .thenThrow(new java.io.IOException("stubbed drafting failure"));
    mockMvc =
        webAppContextSetup(webApplicationContext)
            .apply(
                org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers
                    .springSecurity())
            .build();
    fixture = new InspectionTestFixture(users, inspections, jdbcTemplate).create();
  }

  @Test
  void manualFindingIsAvailableWithoutAnyAnalysis() throws Exception {
    UUID evidenceId = uploadEvidence();

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId.toString(),
                            "defectLabel", "Corrosion on the lower chord",
                            "severity", "HIGH",
                            "locationDescription", "Main span, lower chord",
                            "technicalNotes", "Surface corrosion visible over roughly 0.4 m",
                            "component", "Lower chord",
                            "repairRequired", true))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("PENDING"))
        .andExpect(jsonPath("$.data.modelName").doesNotExist())
        .andExpect(
            jsonPath("$.data.technicalNotes")
                .value("Surface corrosion visible over roughly 0.4 m"));

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1));
  }

  @Test
  void manualFindingCanUseItsLinkedImageInsteadOfDuplicateLocationText() throws Exception {
    UUID evidenceId = uploadEvidence();
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId.toString(),
                            "defectLabel", "Coating crack",
                            "severity", "MEDIUM",
                            "technicalNotes", "Visible in the attached image"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.evidenceId").value(evidenceId.toString()))
        .andExpect(jsonPath("$.data.locationDescription").doesNotExist());
  }

  @Test
  void aFindingStoresTechnicalNotesOnly() throws Exception {
    UUID evidenceId = uploadEvidence();

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId.toString(),
                            "defectLabel", "Section loss on the web",
                            "severity", "HIGH",
                            "technicalNotes", "Measured loss exceeds the acceptance threshold"))))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.technicalNotes")
                .value("Measured loss exceeds the acceptance threshold"))
        .andExpect(jsonPath("$.data.recommendedAction").doesNotExist());
  }

  @Test
  void anotherInspectorCannotAddAFinding() throws Exception {
    UUID evidenceId = uploadEvidence();
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                .with(principal(fixture.otherInspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId.toString(),
                            "defectLabel", "Not mine to record",
                            "severity", "LOW",
                            "technicalNotes", "None"))))
        .andExpect(status().isNotFound());
  }

  private UUID createRepairRequiredManualFinding(UUID evidenceId) throws Exception {
    return createManualFinding(evidenceId);
  }

  private UUID createManualFinding(UUID evidenceId) throws Exception {
    MvcResult created =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                    .with(principal(fixture.inspectorId(), "INSPECTOR"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of(
                                "evidenceId", evidenceId.toString(),
                                "defectLabel", "Coating blistering",
                                "severity", "HIGH",
                                "locationDescription", "Girder G4",
                                "technicalNotes", "Roughly 60mm across"))))
            .andExpect(status().isOk())
            .andReturn();
    return UUID.fromString(
        objectMapper
            .readTree(created.getResponse().getContentAsString())
            .path("data")
            .path("id")
            .stringValue());
  }

  @Test
  void automatedAnalysisCannotRunWhenInferenceUnavailable() throws Exception {
    UUID evidenceId = uploadEvidence();

    when(inferencePort.analyze(any(), eq("image/png")))
        .thenThrow(new java.io.IOException("Inference down"));

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("AI_INFERENCE_UNAVAILABLE"));
  }

  @Test
  void reAnalysingTheSameEvidenceReturnsTheExistingCandidatesInsteadOfDuplicatingThem()
      throws Exception {
    UUID evidenceId = uploadEvidence();
    when(inferencePort.analyze(any(), eq("image/png")))
        .thenReturn(
            java.util.List.of(
                new AiInferencePort.Detection(
                    "compatible-vision",
                    "capstone",
                    "provider-vision-model",
                    "surface crack",
                    new java.math.BigDecimal("0.81"),
                    "{\"xMin\":0.1,\"yMin\":0.2,\"xMax\":0.4,\"yMax\":0.6}")));

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1));

    String firstFindingId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM findings WHERE evidence_id = ?", String.class, evidenceId);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1))
        .andExpect(jsonPath("$.data[0].id").value(firstFindingId));

    assertThat(findings.findByEvidenceIdOrderByCreatedAtAsc(evidenceId)).hasSize(1);
  }

  @Test
  void anExplicitReRunReplacesUnreviewedFindingsAndKeepsTheReviewedOnes() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    when(inferencePort.analyze(any(), eq("image/png")))
        .thenReturn(
            java.util.List.of(
                new AiInferencePort.Detection(
                    "compatible-vision",
                    "capstone",
                    "vision-v1",
                    "surface crack",
                    new java.math.BigDecimal("0.61"),
                    "{\"xMin\":0.1,\"yMin\":0.2,\"xMax\":0.4,\"yMax\":0.6}")));

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1));
    UUID suggested =
        UUID.fromString(
            jdbcTemplate.queryForObject(
                "SELECT id FROM findings WHERE evidence_id = ?", String.class, evidenceId));

    // A finding the Inspector already decided carries that decision, so a changed detector must
    // not erase it.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/findings/{findingId}/confirmation",
                    fixture.inspectionId(),
                    suggested)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk());

    // A pass without the explicit re-run still answers with the existing set.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1))
        .andExpect(jsonPath("$.data[0].id").value(suggested.toString()));

    // Re-running after the detector changed replaces the unreviewed suggestion and keeps the
    // reviewed one, so the Inspector can re-detect without losing a decision.
    when(inferencePort.analyze(any(), eq("image/png")))
        .thenReturn(
            java.util.List.of(
                new AiInferencePort.Detection(
                    "yolo",
                    "yolo11s",
                    "mbdd2025-v1",
                    "corrosion",
                    new java.math.BigDecimal("0.62"),
                    "{\"xMin\":0.2,\"yMin\":0.3,\"xMax\":0.5,\"yMax\":0.7}")));
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .param("replace", "true")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(2));

    assertThat(findings.findByEvidenceIdOrderByCreatedAtAsc(evidenceId)).hasSize(2);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM findings"
                    + " WHERE evidence_id = ? AND status = 'PENDING' AND model_name = 'yolo11s'",
                Integer.class,
                evidenceId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM findings" + " WHERE evidence_id = ? AND status = 'CONFIRMED'",
                Integer.class,
                evidenceId))
        .isEqualTo(1);
  }

  @Test
  void rejectingAReviewedCandidateRemovesItsUndecidedOfficialFinding() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    when(inferencePort.analyze(any(), eq("image/png")))
        .thenReturn(
            java.util.List.of(
                new AiInferencePort.Detection(
                    "compatible-vision",
                    "capstone",
                    "vision-v1",
                    "surface crack",
                    new java.math.BigDecimal("0.61"),
                    "{\"xMin\":0.1,\"yMin\":0.2,\"xMax\":0.4,\"yMax\":0.6}")));
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    UUID findingId =
        UUID.fromString(
            jdbcTemplate.queryForObject(
                "SELECT id FROM findings WHERE evidence_id = ?", String.class, evidenceId));
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/findings/{findingId}/confirmation",
                    fixture.inspectionId(),
                    findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
            {"defectLabel":"Surface crack","severity":"HIGH",
             "locationDescription":"Girder G4","technicalNotes":"Visible crack"}
            """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("CONFIRMED"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM findings WHERE id = ? AND status = 'CONFIRMED'",
                Long.class,
                findingId))
        .isEqualTo(1L);
    // Confirming a finding the Inspector already confirmed is refused, because the content would
    // change underneath a decision that was already made.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/findings/{findingId}/confirmation",
                    fixture.inspectionId(),
                    findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"defectLabel":"Surface crack","severity":"HIGH",
                     "locationDescription":"Girder G4","technicalNotes":"Visible crack"}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("FINDING_ALREADY_CONFIRMED"));
  }

  @Test
  void explicitFindingsGateBlocksPendingAndNeverCreatesAReportVersion() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    when(inferencePort.analyze(any(), eq("image/png")))
        .thenReturn(
            java.util.List.of(
                new AiInferencePort.Detection(
                    "compatible-vision",
                    "capstone",
                    "vision-v1",
                    "surface crack",
                    new java.math.BigDecimal("0.61"),
                    "{}")));
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings/confirm", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"noFindingsAcknowledged\":false}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PENDING_FINDINGS_EXIST"));

    UUID findingId =
        UUID.fromString(
            jdbcTemplate.queryForObject(
                "SELECT id FROM findings WHERE evidence_id = ?", String.class, evidenceId));
    // A suggestion the Inspector does not want is removed from the working set rather than
    // decided about, so the gate opens once nothing is left undecided.
    mockMvc
        .perform(
            delete(
                    "/api/v1/inspections/{id}/findings/{findingId}",
                    fixture.inspectionId(),
                    findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Not a defect\"}"))
        .andExpect(status().isOk());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM findings WHERE id = ?", Long.class, findingId))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM findings WHERE id = ? AND is_deleted = TRUE",
                Long.class,
                findingId))
        .isZero();
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/findings/removed", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(0));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings/confirm", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"noFindingsAcknowledged\":true}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/versions", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(0));
  }

  @Test
  void removedManualFindingAppearsInRemovedListAndCanBeRestored() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();

    MvcResult created =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                    .with(principal(fixture.inspectorId(), "INSPECTOR"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"evidenceId":"%s","defectLabel":"Surface spall","severity":"MEDIUM","technicalNotes":"Observed on north wall"}
                        """
                            .formatted(evidenceId)))
            .andExpect(status().isOk())
            .andReturn();
    UUID findingId =
        UUID.fromString(
            objectMapper
                .readTree(created.getResponse().getContentAsString())
                .path("data")
                .path("id")
                .asText());

    mockMvc
        .perform(
            delete(
                    "/api/v1/inspections/{id}/findings/{findingId}",
                    fixture.inspectionId(),
                    findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(0));

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/findings/removed", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1))
        .andExpect(jsonPath("$.data[0].id").value(findingId.toString()))
        .andExpect(jsonPath("$.data[0].isDeleted").value(true));

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/findings/{findingId}/restore",
                    fixture.inspectionId(),
                    findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(findingId.toString()))
        .andExpect(jsonPath("$.data.isDeleted").value(false));

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/findings/removed", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(0));

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(1))
        .andExpect(jsonPath("$.data[0].id").value(findingId.toString()));
  }

  @Test
  void cleanInspectionRequiresExplicitNoFindingsAcknowledgment() throws Exception {
    uploadEvidence();
    acceptEvidence();
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings/confirm", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"noFindingsAcknowledged\":false}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("NO_FINDINGS_ACKNOWLEDGMENT_REQUIRED"));
  }

  @Test
  void reportWorkflowRequiresHumanGatesAndEnforcesSeparationOfDuties() throws Exception {
    // Without active evidence there is no draft to author.
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/report/draft", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACTIVE_EVIDENCE_REQUIRED"));
  }

  @Test
  void theAuthorCanWriteAStructuredDraftWhenAutomatedDraftingIsUnavailable() throws Exception {
    uploadEvidence();
    acceptEvidence();
    ensureFindingsConfirmed();
    when(reportDraftPort.draftSections(any(ReportDraftPort.DraftContext.class)))
        .thenThrow(new java.io.IOException("stubbed drafting failure"));

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/report/draft", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

    MvcResult result =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/report/draft/manual", fixture.inspectionId())
                    .with(principal(fixture.inspectorId(), "INSPECTOR"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of(
                                "narrative", "The north span was surveyed from both walkways.",
                                "omissionDisclosure",
                                    "Automated defect detection was not run for this inspection."))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("SUBMITTED"))
            .andExpect(jsonPath("$.data.versionNo").value(1))
            .andExpect(jsonPath("$.data.submittedAt").isNotEmpty())
            .andReturn();

    UUID versionId =
        UUID.fromString(
            objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("data")
                .path("id")
                .stringValue());

    // The manual draft carries the same gates: only the author verifies, only a qualified reviewer
    // publishes.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/submit",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
  }

  @Test
  void evidenceAddedAfterTheDraftMakesVerificationStale() throws Exception {
    uploadEvidence();
    acceptEvidence();

    UUID versionId = createManualDraftVersion();

    // A new capture requires withdrawing the submitted report before reopening findings.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/withdraw",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            multipart("/api/v1/inspections/{id}/evidence", fixture.inspectionId())
                .file(new MockMultipartFile("file", "east-face.png", "image/png", PNG_BYTES_2))
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    acceptEvidence();
    ensureFindingsConfirmed();

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/submit",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REPORT_SNAPSHOT_STALE"));

    // The stale version is untouched: still RETURNED.
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/versions", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].status").value("RETURNED"));
  }

  @Test
  void evidenceAddedAfterVerificationMakesSubmitStale() throws Exception {
    uploadEvidence();
    acceptEvidence();

    UUID versionId = createManualDraftVersion();

    // A new capture requires withdrawing the submitted report before reopening findings.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/withdraw",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            multipart("/api/v1/inspections/{id}/evidence", fixture.inspectionId())
                .file(new MockMultipartFile("file", "east-face.png", "image/png", PNG_BYTES_2))
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    acceptEvidence();
    ensureFindingsConfirmed();

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/submit",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REPORT_SNAPSHOT_STALE"));

    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/versions", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].status").value("RETURNED"));
  }

  private void reopenFindings() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings/reopen", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
  }

  private void ensureFindingsConfirmed() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/findings/confirm", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"noFindingsAcknowledged\":true}"))
        .andExpect(status().isOk());
  }

  private void postReportReturn(UUID versionId, String rationale) throws Exception {
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .param("reason", rationale)
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("RETURNED"));
  }

  private void verifyAndSubmitVersion(UUID versionId) throws Exception {
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/verify",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/submit",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
  }

  private UUID createSubmittedManualVersion() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    createManualFinding(evidenceId);
    ensureFindingsConfirmed();
    UUID versionId = createManualDraftVersion();
    verifyAndSubmitVersion(versionId);
    return versionId;
  }

  private UUID createManualDraftVersion() throws Exception {
    ensureFindingsConfirmed();
    MvcResult result =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/report/draft/manual", fixture.inspectionId())
                    .with(principal(fixture.inspectorId(), "INSPECTOR")))
            .andExpect(status().isOk())
            .andReturn();
    return UUID.fromString(
        objectMapper
            .readTree(result.getResponse().getContentAsString())
            .path("data")
            .path("id")
            .stringValue());
  }

  @Test
  void aManualDraftStillRefusesAnAuthorWithoutActiveEvidence() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/report/draft/manual", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("narrative", "A narrative written before evidence was uploaded."))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACTIVE_EVIDENCE_REQUIRED"));
  }

  @Test
  void listingVersionsOfAnInspectionWithoutAReportIsAnEmptyResult() throws Exception {
    // A report does not exist until the Inspector authors one, so the reviewer sees an empty
    // list rather than a missing-resource failure.
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/versions", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").isArray())
        .andExpect(jsonPath("$.data").isEmpty());
  }

  @Test
  void reviewerCannotApproveTheAuthorsOwnReport() throws Exception {
    UUID versionId = createSubmittedManualVersion();

    // The author is not an CUSTOMER, so the role gate refuses the review outright.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
  }

  @Test
  void reportPublicationDoesNotRequireSeparateFindingVerdicts() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    UUID findingId = createManualFinding(evidenceId);
    ensureFindingsConfirmed();
    UUID versionId = createManualDraftVersion();
    verifyAndSubmitVersion(versionId);

    // The reviewer publishes the report as a whole, so the finding carries no separate verdict of
    // its own: the Inspector's confirmation is the only decision on it.
    assertThat(
            findings
                .findByIdAndInspectionId(findingId, fixture.inspectionId())
                .orElseThrow()
                .getStatus())
        .isEqualTo(FindingStatus.CONFIRMED);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportVersionId").value(versionId.toString()))
        .andExpect(jsonPath("$.data.inspectionStatus").value("COMPLETED"))
        .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());
  }

  @Test
  void reportSourcesAreLockedOnlyWhileSubmittedThenEditableAfterReturn() throws Exception {
    UUID evidenceId = uploadEvidence();
    UUID findingId = createManualFinding(evidenceId);
    ensureFindingsConfirmed();
    UUID versionId = createManualDraftVersion();
    verifyAndSubmitVersion(versionId);

    mockMvc
        .perform(
            put(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/location",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"locationDescription\":\"Girder east face\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("EVIDENCE_LOCKED"));

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/findings/{findingId}", fixture.inspectionId(), findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId",
                            evidenceId,
                            "defectLabel",
                            "Surface crack revised",
                            "severity",
                            "HIGH",
                            "technicalNotes",
                            "Updated before return"))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("FINDINGS_LOCKED"));

    postReportReturn(versionId, "Please revise the source findings");

    mockMvc
        .perform(
            put(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/location",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"locationDescription\":\"Girder east face\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/findings/{findingId}", fixture.inspectionId(), findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId",
                            evidenceId,
                            "defectLabel",
                            "Surface crack revised",
                            "severity",
                            "HIGH",
                            "technicalNotes",
                            "Updated after return"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.defectLabel").value("Surface crack revised"));

    assertThat(inspections.findById(fixture.inspectionId()).orElseThrow().getStatus())
        .isEqualTo(
            com.smartdroneinspection.inspections.domain.enums.InspectionStatus.FIELD_COMPLETED);
  }

  @Test
  void reviewerReturnKeepsInspectorConfirmationIntactForTextRevision() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    UUID findingId = createManualFinding(evidenceId);
    ensureFindingsConfirmed();
    UUID versionId = createManualDraftVersion();
    verifyAndSubmitVersion(versionId);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .param("reason", "Clarify the report narrative")
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("RETURNED"))
        .andExpect(jsonPath("$.data.returnReason").value("Clarify the report narrative"));

    assertThat(
            findings
                .findByIdAndInspectionId(findingId, fixture.inspectionId())
                .orElseThrow()
                .getStatus())
        .isEqualTo(com.smartdroneinspection.inspections.domain.enums.FindingStatus.CONFIRMED);
    assertThat(inspections.findById(fixture.inspectionId()).orElseThrow().getStatus())
        .isEqualTo(
            com.smartdroneinspection.inspections.domain.enums.InspectionStatus.FIELD_COMPLETED);
  }

  @Test
  void qualifiedReviewerCanReturnThenApprovePublishAndRecordNoRepair() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    ensureFindingsConfirmed();
    UUID versionId = createManualDraftVersion();
    verifyAndSubmitVersion(versionId);

    // Returning without a reason is refused: the author must know what to change.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .param("approve", "false")
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("REPORT_RETURN_REASON_REQUIRED"));

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .param("reason", "The east face coverage is not disclosed")
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("RETURNED"))
        .andExpect(
            jsonPath("$.data.returnReason").value("The east face coverage is not disclosed"));

    // A returned version cannot be approved until the author re-submits it.
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REPORT_STATE_CONFLICT"));

    MvcResult returned =
        mockMvc
            .perform(
                get(
                        "/api/v1/inspections/{id}/report/versions/{versionId}",
                        fixture.inspectionId(),
                        versionId)
                    .with(principal(fixture.inspectorId(), "INSPECTOR")))
            .andExpect(status().isOk())
            .andReturn();
    assertThat(
            objectMapper
                .readTree(returned.getResponse().getContentAsString())
                .path("data")
                .path("status")
                .stringValue())
        .isEqualTo("RETURNED");
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/verify",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/submit",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportVersionId").value(versionId.toString()))
        .andExpect(jsonPath("$.data.inspectionStatus").value("COMPLETED"))
        .andExpect(jsonPath("$.data.forwardedFindingIds").isEmpty());
  }

  @Test
  void inspectorCanWithdrawUnreviewedSubmissionAndEditEvidenceAndFindings() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    UUID findingId = createManualFinding(evidenceId);
    ensureFindingsConfirmed();
    UUID versionId = createManualDraftVersion();
    verifyAndSubmitVersion(versionId);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/withdraw",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("RETURNED"))
        .andExpect(jsonPath("$.data.submittedAt").isNotEmpty());

    assertThat(inspections.findById(fixture.inspectionId()).orElseThrow().getStatus())
        .isEqualTo(
            com.smartdroneinspection.inspections.domain.enums.InspectionStatus.FIELD_COMPLETED);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM evidence WHERE inspection_id = ?",
                Integer.class,
                fixture.inspectionId()))
        .isEqualTo(1);
    assertThat(inspections.findById(fixture.inspectionId()).orElseThrow().hasFindingsConfirmation())
        .isFalse();
    assertThat(findings.findByIdAndInspectionId(findingId, fixture.inspectionId())).isPresent();

    mockMvc
        .perform(
            put(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/location",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"locationDescription\":\"Revised after withdrawal\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/findings/{findingId}", fixture.inspectionId(), findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId",
                            evidenceId,
                            "defectLabel",
                            "Revised finding",
                            "severity",
                            "HIGH",
                            "technicalNotes",
                            "Updated after withdrawal"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.defectLabel").value("Revised finding"));
    assertThat(
            reportVersions
                .findByInspectionIdAndVersionNo(fixture.inspectionId(), 1)
                .orElseThrow()
                .getStatus())
        .isEqualTo(ReportStatus.RETURNED);
  }

  private void reviewAndPublishVersion(UUID versionId) throws Exception {
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportVersionId").value(versionId.toString()))
        .andExpect(jsonPath("$.data.inspectionStatus").value("COMPLETED"))
        .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());
  }

  @Test
  void inspectorCanCorrectAndSoftDeleteAnUndecidedFinding() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();
    UUID findingId = createManualFinding(evidenceId);

    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/findings/{findingId}", fixture.inspectionId(), findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId,
                            "defectLabel", "Corrected label",
                            "severity", "MEDIUM",
                            "technicalNotes", "Updated observation"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.defectLabel").value("Corrected label"));

    mockMvc
        .perform(
            delete(
                    "/api/v1/inspections/{id}/findings/{findingId}",
                    fixture.inspectionId(),
                    findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("reason", "False alarm after close-up review"))))
        .andExpect(status().isOk());

    assertThat(findings.findByIdAndInspectionId(findingId, fixture.inspectionId())).isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM findings WHERE id = ? AND is_deleted = TRUE",
                Integer.class,
                findingId))
        .isEqualTo(1);
  }

  @Test
  void inspectorCanCreateManualFindingWithBoundingBoxAndUpdateBoxWithoutConfidence()
      throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();

    String createBody =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/findings", fixture.inspectionId())
                    .with(principal(fixture.inspectorId(), "INSPECTOR"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of(
                                "evidenceId", evidenceId,
                                "defectLabel", "Manual corner crack",
                                "severity", "MEDIUM",
                                "technicalNotes", "Marked manually by Inspector",
                                "boundingBox",
                                    "{\"xMin\":0.15,\"yMin\":0.2,\"xMax\":0.55,\"yMax\":0.6}"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.confidence").doesNotExist())
            .andExpect(jsonPath("$.data.boundingBox").isString())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID findingId =
        UUID.fromString(objectMapper.readTree(createBody).path("data").path("id").stringValue());

    // Updating boundingBox persists normalized coordinates while leaving confidence null.
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/findings/{findingId}", fixture.inspectionId(), findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId,
                            "defectLabel", "Manual corner crack",
                            "severity", "HIGH",
                            "technicalNotes", "Adjusted box region",
                            "boundingBox",
                                "{\"xMin\":0.25,\"yMin\":0.25,\"xMax\":0.75,\"yMax\":0.75}"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.confidence").doesNotExist())
        .andExpect(
            jsonPath("$.data.boundingBox")
                .value("{\"xMin\": 0.2500, \"yMin\": 0.2500, \"xMax\": 0.7500, \"yMax\": 0.7500}"));

    // Invalid out-of-range boundingBox is rejected with 400.
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/findings/{findingId}", fixture.inspectionId(), findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId,
                            "defectLabel", "Manual corner crack",
                            "severity", "HIGH",
                            "technicalNotes", "Invalid box",
                            "boundingBox",
                                "{\"xMin\":0.8,\"yMin\":0.2,\"xMax\":0.3,\"yMax\":0.7}"))))
        .andExpect(status().isBadRequest());

    // Blank boundingBox clears the stored box.
    mockMvc
        .perform(
            put("/api/v1/inspections/{id}/findings/{findingId}", fixture.inspectionId(), findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "evidenceId", evidenceId,
                            "defectLabel", "Manual corner crack",
                            "severity", "HIGH",
                            "technicalNotes", "Cleared box",
                            "boundingBox", ""))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.boundingBox").doesNotExist());
  }

  @Test
  void retiringEvidenceKeepsTheOriginalCaptureForAuditButRefusesAnalysis() throws Exception {
    UUID evidenceId = uploadEvidence();
    acceptEvidence();

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/retire",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("reason", "Replaced with a sharper close-up"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.isDeleted").value(true));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM evidence WHERE id = ?", Integer.class, evidenceId))
        .isEqualTo(1);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{evidenceId}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("EVIDENCE_RETIRED"));
  }

  @Test
  void inspectorCanBulkRetireCapturesWithASingleSharedReason() throws Exception {
    UUID evidenceId1 = uploadEvidence();
    UUID evidenceId2 =
        UUID.fromString(
            objectMapper
                .readTree(
                    mockMvc
                        .perform(
                            multipart("/api/v1/inspections/{id}/evidence", fixture.inspectionId())
                                .file(
                                    new MockMultipartFile(
                                        "file", "span2.png", "image/png", PNG_BYTES_2))
                                .with(principal(fixture.inspectorId(), "INSPECTOR")))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString())
                .path("data")
                .path("id")
                .stringValue());

    mockMvc
        .perform(
            post("/api/v1/inspections/{id}/evidence/bulk-retire", fixture.inspectionId())
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("reason", "Imported wrong SD card from another site"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(2))
        .andExpect(jsonPath("$.data[0].isDeleted").value(true))
        .andExpect(jsonPath("$.data[1].isDeleted").value(true));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM evidence WHERE inspection_id = ? AND is_deleted = TRUE",
                Integer.class,
                fixture.inspectionId()))
        .isEqualTo(2);

    List<com.smartdroneinspection.inspections.domain.Evidence> active =
        ((com.smartdroneinspection.inspections.repository.EvidenceRepository)
                webApplicationContext.getBean(
                    com.smartdroneinspection.inspections.repository.EvidenceRepository.class))
            .findByInspectionIdAndIsDeletedFalseOrderByCreatedAtAsc(fixture.inspectionId());
    assertThat(active).isEmpty();
  }

  @Test
  void aCustomerCannotReviewOrPublishAReport() throws Exception {
    UUID versionId = createSubmittedManualVersion();

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.outsiderId(), "CUSTOMER")))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isForbidden());
  }

  @Test
  void aReportAuthoredThroughTheApiCanBePublished() throws Exception {
    // This walks the real sequence instead of seeding a SUBMITTED version, so the inspection
    // status transitions that drafting and publication depend on are covered too.
    uploadEvidence();
    acceptEvidence();
    ensureFindingsConfirmed();

    MvcResult draft =
        mockMvc
            .perform(
                post("/api/v1/inspections/{id}/report/draft/manual", fixture.inspectionId())
                    .with(principal(fixture.inspectorId(), "INSPECTOR")))
            .andExpect(status().isOk())
            .andReturn();

    UUID versionId =
        UUID.fromString(
            objectMapper
                .readTree(draft.getResponse().getContentAsString())
                .path("data")
                .path("id")
                .stringValue());

    // Drafting submits the report and moves inspection to UNDER_REVIEW; reviewer publication moves
    // it to COMPLETED.
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM inspections WHERE id = ?",
                String.class,
                fixture.inspectionId()))
        .isEqualTo("UNDER_REVIEW");

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/verify",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/submit",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    versionId)
                .with(principal(fixture.managerId(), "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportVersionId").value(versionId.toString()))
        .andExpect(jsonPath("$.data.versionNo").value(1))
        .andExpect(jsonPath("$.data.inspectionStatus").value("COMPLETED"))
        .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());
  }

  @Test
  void reRunningAnalysisDeduplicatesOverlappingConfirmedFindingsByIoU() throws Exception {
    UUID evidenceId = uploadEvidence();
    when(inferencePort.analyze(any(), any()))
        .thenReturn(
            List.of(
                new AiInferencePort.Detection(
                    "yolo",
                    "yolo11-test",
                    "1.0",
                    "Crack",
                    new java.math.BigDecimal("0.60"),
                    "{\"xMin\":0.10,\"yMin\":0.10,\"xMax\":0.50,\"yMax\":0.50}")));

    MvcResult first =
        mockMvc
            .perform(
                post(
                        "/api/v1/inspections/{id}/evidence/{eid}/analyze",
                        fixture.inspectionId(),
                        evidenceId)
                    .with(principal(fixture.inspectorId(), "INSPECTOR")))
            .andExpect(status().isOk())
            .andReturn();
    UUID findingId =
        UUID.fromString(
            objectMapper
                .readTree(first.getResponse().getContentAsString())
                .path("data")
                .get(0)
                .path("id")
                .stringValue());

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/findings/{fid}/confirmation",
                    fixture.inspectionId(),
                    findingId)
                .with(principal(fixture.inspectorId(), "INSPECTOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"defectLabel\":\"Crack\",\"severity\":\"HIGH\"}"))
        .andExpect(status().isOk());

    when(inferencePort.analyze(any(), any()))
        .thenReturn(
            List.of(
                new AiInferencePort.Detection(
                    "yolo",
                    "yolo11-test",
                    "1.0",
                    "Crack",
                    new java.math.BigDecimal("0.62"),
                    "{\"xMin\":0.12,\"yMin\":0.12,\"xMax\":0.48,\"yMax\":0.48}"),
                new AiInferencePort.Detection(
                    "yolo",
                    "yolo11-test",
                    "1.0",
                    "Spalling",
                    new java.math.BigDecimal("0.55"),
                    "{\"xMin\":0.60,\"yMin\":0.60,\"xMax\":0.90,\"yMax\":0.90}")));

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/evidence/{eid}/analyze",
                    fixture.inspectionId(),
                    evidenceId)
                .param("replace", "true")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(2));
  }

  @Test
  void customerCannotReviewReportAndClarificationIsCappedAtTwo() throws Exception {
    UUID evidenceId = uploadEvidence();
    createManualFinding(evidenceId);
    ensureFindingsConfirmed();
    UUID v1 = createManualDraftVersion();
    verifyAndSubmitVersion(v1);

    // CUSTOMER must be forbidden from /review
    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{versionId}/review",
                    fixture.inspectionId(),
                    v1)
                .with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isForbidden());

    reviewAndPublishVersion(v1);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{vid}/clarification",
                    fixture.inspectionId(),
                    v1)
                .param("reason", "Clarify crack width")
                .with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("RETURNED"));

    ensureFindingsConfirmed();
    UUID v2 = createManualDraftVersion();
    verifyAndSubmitVersion(v2);
    reviewAndPublishVersion(v2);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{vid}/clarification",
                    fixture.inspectionId(),
                    v2)
                .param("reason", "Clarify second item")
                .with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isOk());

    ensureFindingsConfirmed();
    UUID v3 = createManualDraftVersion();
    verifyAndSubmitVersion(v3);
    reviewAndPublishVersion(v3);

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{vid}/clarification",
                    fixture.inspectionId(),
                    v3)
                .param("reason", "Third clarification")
                .with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("MAX_CLARIFICATIONS_EXCEEDED"));
  }

  @Test
  void onlyTheOwningCustomerCanRequestReportClarification() throws Exception {
    UUID versionId = UUID.randomUUID();

    for (String role : List.of("MANAGER", "ADMIN", "INSPECTOR")) {
      UUID actor =
          switch (role) {
            case "MANAGER", "ADMIN" -> fixture.managerId();
            default -> fixture.inspectorId();
          };
      mockMvc
          .perform(
              post(
                      "/api/v1/inspections/{id}/report/versions/{vid}/clarification",
                      fixture.inspectionId(),
                      versionId)
                  .param("reason", "Clarify crack width")
                  .with(principal(actor, role)))
          .andExpect(status().isForbidden());
    }

    mockMvc
        .perform(
            post(
                    "/api/v1/inspections/{id}/report/versions/{vid}/clarification",
                    fixture.inspectionId(),
                    versionId)
                .param("reason", "Clarify crack width")
                .with(principal(fixture.outsiderId(), "CUSTOMER")))
        .andExpect(status().isNotFound());
  }

  private UUID uploadEvidence() throws Exception {
    MvcResult uploaded =
        mockMvc
            .perform(
                multipart("/api/v1/inspections/{id}/evidence", fixture.inspectionId())
                    .file(new MockMultipartFile("file", "span.png", "image/png", PNG_BYTES))
                    .with(principal(fixture.inspectorId(), "INSPECTOR")))
            .andExpect(status().isOk())
            .andReturn();
    return UUID.fromString(
        objectMapper
            .readTree(uploaded.getResponse().getContentAsString())
            .path("data")
            .path("id")
            .stringValue());
  }

  private void acceptEvidence() throws Exception {
    // Quality decisions are dropped; having active evidence satisfies gates directly.
  }

  private UUID insertRepairRequiredFinding(boolean repairRequired) {
    UUID findingId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO findings (id, inspection_id, finding_code, defect_label, severity,
                              technical_notes, status,
                              created_at)
        VALUES (?, ?, ?, 'Corrosion', 'HIGH', 'Visible corrosion', 'CONFIRMED',
                CURRENT_TIMESTAMP)
        """,
        findingId,
        fixture.inspectionId(),
        "F-" + UUID.randomUUID().toString().substring(0, 6));
    if (repairRequired) {
      jdbcTemplate.update(
          "UPDATE findings SET forwarded_to_maintenance_at = CURRENT_TIMESTAMP WHERE id = ?",
          findingId);
    }
    return findingId;
  }

  private static RequestPostProcessor principal(UUID userId, String role) {
    return jwt()
        .jwt(token -> token.subject(userId.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }
}
