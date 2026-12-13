package com.smartdroneinspection.contracts.api;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.smartdroneinspection.contracts.api.dto.response.ContractDepositPolicyResponse;
import com.smartdroneinspection.contracts.api.dto.response.SepayPaymentLinkResponse;
import com.smartdroneinspection.contracts.api.dto.response.VnPayPaymentLinkResponse;
import com.smartdroneinspection.contracts.service.ContractWorkflowService;
import com.smartdroneinspection.shared.exception.GlobalExceptionHandler;
import com.smartdroneinspection.shared.exception.ProblemText;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ContractWorkflowControllerTest {

  private ContractWorkflowService workflow;
  private MockMvc mockMvc;
  private final UUID managerId = UUID.randomUUID();
  private final UUID requestId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    workflow = mock(ContractWorkflowService.class);
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .subject(managerId.toString())
            .claim("roles", java.util.List.of("MANAGER"))
            .build();
    mockMvc = buildMockMvc(jwt);
  }

  private MockMvc buildMockMvc(Jwt jwt) {
    var resolver =
        new org.springframework.web.method.support.HandlerMethodArgumentResolver() {
          @Override
          public boolean supportsParameter(org.springframework.core.MethodParameter parameter) {
            return parameter.hasParameterAnnotation(
                org.springframework.security.core.annotation.AuthenticationPrincipal.class);
          }

          @Override
          public Object resolveArgument(
              org.springframework.core.MethodParameter parameter,
              org.springframework.web.method.support.ModelAndViewContainer container,
              org.springframework.web.context.request.NativeWebRequest request,
              org.springframework.web.bind.support.WebDataBinderFactory binderFactory) {
            return jwt;
          }
        };
    ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
    messages.setBasename("messages");
    messages.setDefaultEncoding("UTF-8");
    return MockMvcBuilders.standaloneSetup(new ContractWorkflowController(workflow))
        .setCustomArgumentResolvers(resolver)
        .setControllerAdvice(new GlobalExceptionHandler(new ProblemText(messages)))
        .build();
  }

  @Test
  void downloadsSignedContractAsAttachmentWithoutExposingObjectKey() throws Exception {
    when(workflow.openSignedContract(managerId, requestId))
        .thenReturn(
            new ContractWorkflowService.SignedContractFile(
                "signed-contract.pdf",
                "application/pdf",
                8L,
                new ByteArrayInputStream("%PDF-e2e".getBytes())));

    mockMvc
        .perform(get("/api/v1/contracts/requests/{requestId}/signed-contract", requestId))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.APPLICATION_PDF))
        .andExpect(content().bytes("%PDF-e2e".getBytes()))
        .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "8"))
        .andExpect(
            header()
                .string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    org.hamcrest.Matchers.containsString("filename=\"signed-contract.pdf\"")));

    verify(workflow).openSignedContract(managerId, requestId);
  }

  @Test
  void managerCanClaimServiceRequest() throws Exception {
    mockMvc
        .perform(post("/api/v1/contracts/requests/{requestId}/claim", requestId))
        .andExpect(status().isOk());

    verify(workflow).claimRequest(managerId, requestId);
  }

  @Test
  void adminCanReassignServiceRequest() throws Exception {
    UUID newManagerId = UUID.randomUUID();
    Jwt adminJwt =
        Jwt.withTokenValue("admin-test-token")
            .header("alg", "none")
            .subject(managerId.toString())
            .claim("roles", java.util.List.of("ADMIN"))
            .build();
    mockMvc = buildMockMvc(adminJwt);

    mockMvc
        .perform(
            put("/api/v1/contracts/requests/{requestId}/manager-assignment", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"managerId\":\"" + newManagerId + "\"}"))
        .andExpect(status().isOk());

    verify(workflow).reassignRequest(managerId, requestId, newManagerId);
  }

  @Test
  void uploadsMultipartMessageAndFiles() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile(
            "files", "proof.png", "image/png", new byte[] {(byte) 0x89, 'P', 'N', 'G'});

    mockMvc
        .perform(
            multipart("/api/v1/contracts/requests/{requestId}/messages", requestId)
                .file(file)
                .param("body", "See this image"))
        .andExpect(status().isOk());

    verify(workflow)
        .postMessage(
            org.mockito.ArgumentMatchers.eq(managerId),
            org.mockito.ArgumentMatchers.eq(requestId),
            org.mockito.ArgumentMatchers.eq("See this image"),
            org.mockito.ArgumentMatchers.argThat(
                files ->
                    files != null
                        && files.size() == 1
                        && "proof.png".equals(files.getFirst().getOriginalFilename())));
  }

  @Test
  void marksMessagesAsRead() throws Exception {
    mockMvc
        .perform(post("/api/v1/contracts/requests/{requestId}/messages/read", requestId))
        .andExpect(status().isOk());

    verify(workflow).markMessagesRead(managerId, requestId);
  }

  @Test
  void listsActivePartnerCapabilities() throws Exception {
    when(workflow.listPartnerCapabilities(managerId))
        .thenReturn(
            java.util.List.of(
                new com.smartdroneinspection.contracts.service.PartnerRegistryService
                    .DroneFeatureOption(
                    "THERMAL_CAMERA", "Camera nhiệt", "Thermal Camera", 1, true, "CAPABILITY")));

    mockMvc
        .perform(get("/api/v1/contracts/requests/partner-capabilities"))
        .andExpect(status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].code")
                .value("THERMAL_CAMERA"));

    verify(workflow).listPartnerCapabilities(managerId);
  }

  @Test
  void evaluatesPartnerCandidatesForServiceRequest() throws Exception {
    UUID inspectorId = UUID.randomUUID();
    UUID droneId = UUID.randomUUID();
    when(workflow.evaluatePartnerCandidates(
            org.mockito.ArgumentMatchers.eq(managerId),
            org.mockito.ArgumentMatchers.eq(requestId),
            org.mockito.ArgumentMatchers.any()))
        .thenReturn(
            java.util.List.of(
                com.smartdroneinspection.contracts.api.dto.response.PartnerCandidateResponse.from(
                    new com.smartdroneinspection.contracts.service.PartnerCandidateEvaluation
                        .Result(
                        inspectorId,
                        droneId,
                        "Tran Minh Quan",
                        "https://cdn.example.test/avatars/quan.png",
                        "SDI-700",
                        "Matrice 350 RTK",
                        true,
                        java.util.List.of("THERMAL_CAMERA", "RTK_POSITIONING"),
                        com.smartdroneinspection.contracts.service.PartnerCandidateEvaluation.Status
                            .PASS,
                        com.smartdroneinspection.contracts.service.PartnerCandidateEvaluation.Status
                            .MATCH,
                        new java.math.BigDecimal("120.0"),
                        new java.math.BigDecimal("80.00"),
                        new java.math.BigDecimal("1200.00"),
                        java.util.List.of(),
                        java.util.List.of(),
                        "Evaluation is advisory. It does not confirm a flight permit or clearance."))));

    mockMvc
        .perform(
            post("/api/v1/contracts/requests/{requestId}/partner-candidates", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "plannedStartAt": "2026-12-04T01:00:00Z",
                      "plannedEndAt": "2026-12-04T03:00:00Z",
                      "requiredDroneFeatureCodes": ["THERMAL_CAMERA"]
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].inspectorAvatarUrl")
                .value("https://cdn.example.test/avatars/quan.png"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].droneHasImage")
                .value(true))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].droneFeatureCodes")
                .value(
                    org.hamcrest.Matchers.containsInAnyOrder("THERMAL_CAMERA", "RTK_POSITIONING")))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].eligibility")
                .value("PASS"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].capabilityFit")
                .value("MATCH"));
  }

  @Test
  void updatesInspectionItemsForServiceRequest() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/contracts/requests/{requestId}/inspection-items", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "inspectionItems": ["Roof membrane", "Anchor bolts"]
                    }
                    """))
        .andExpect(status().isOk());

    verify(workflow)
        .updateInspectionItems(
            managerId, requestId, java.util.List.of("Roof membrane", "Anchor bolts"));
  }

  @Test
  void evaluatesPartnerCandidatesWithServerPagination() throws Exception {
    when(workflow.evaluatePartnerCandidatesPaged(
            org.mockito.ArgumentMatchers.eq(managerId),
            org.mockito.ArgumentMatchers.eq(requestId),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.eq(2),
            org.mockito.ArgumentMatchers.eq(6),
            org.mockito.ArgumentMatchers.eq("Matrice"),
            org.mockito.ArgumentMatchers.eq("ELIGIBLE_ONLY"),
            org.mockito.ArgumentMatchers.eq("COVERS_STRUCTURE"),
            org.mockito.ArgumentMatchers.isNull(),
            org.mockito.ArgumentMatchers.eq("THERMAL_CAMERA")))
        .thenReturn(
            new com.smartdroneinspection.contracts.api.dto.response.PartnerCandidatePageResponse(
                java.util.List.of(), 2, 6, 8, 2, 8, 1, 9));

    mockMvc
        .perform(
            post("/api/v1/contracts/requests/{requestId}/partner-candidates/paged", requestId)
                .param("page", "2")
                .param("pageSize", "6")
                .param("search", "Matrice")
                .param("eligibility", "ELIGIBLE_ONLY")
                .param("altitude", "COVERS_STRUCTURE")
                .param("capabilityCode", "THERMAL_CAMERA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "plannedStartAt": "2026-12-04T01:00:00Z",
                      "plannedEndAt": "2026-12-04T03:00:00Z",
                      "requiredDroneFeatureCodes": ["THERMAL_CAMERA"]
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.page")
                .value(2))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.totalCount")
                .value(8))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.eligibleCount")
                .value(8))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.unavailableCount")
                .value(1));
  }

  @Test
  void managerCanCancelRequestAndUndispatchedOccurrence() throws Exception {
    UUID occurrenceId = UUID.randomUUID();
    mockMvc
        .perform(
            post("/api/v1/contracts/requests/{requestId}/cancel", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"No restricted airspace permit\"}"))
        .andExpect(status().isOk());

    verify(workflow).cancelRequest(managerId, requestId, "No restricted airspace permit");

    mockMvc
        .perform(
            post(
                    "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/cancel",
                    requestId,
                    occurrenceId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Inspector declined restricted permit\"}"))
        .andExpect(status().isOk());

    verify(workflow)
        .cancelOccurrence(
            managerId, requestId, occurrenceId, "Inspector declined restricted permit");

    mockMvc
        .perform(
            post(
                "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/unassign",
                requestId,
                occurrenceId))
        .andExpect(status().isOk());

    verify(workflow).unassignOccurrence(managerId, requestId, occurrenceId);
  }

  @Test
  void depositEndpointsDelegateToWorkflowServiceAndStreamCashReceipt() throws Exception {
    when(workflow.getDepositPolicy(managerId))
        .thenReturn(new ContractDepositPolicyResponse(new BigDecimal("30.00")));
    when(workflow.createDepositSepayLink(managerId, requestId))
        .thenReturn(
            new SepayPaymentLinkResponse(12345L, "https://qr", "SDI12345", 9000000L, "12345"));
    when(workflow.createDepositVnPayLink(managerId, requestId, "127.0.0.1", true))
        .thenReturn(
            new VnPayPaymentLinkResponse(12345L, "https://vnpay.test/pay", 9000000L, "12345"));
    when(workflow.openDepositReceipt(managerId, requestId))
        .thenReturn(
            new ContractWorkflowService.DownloadedContract(
                "cash-receipt.pdf",
                "application/pdf",
                7L,
                new ByteArrayInputStream("%PDF-14".getBytes())));

    mockMvc.perform(get("/api/v1/contracts/requests/deposit-policy")).andExpect(status().isOk());

    mockMvc
        .perform(post("/api/v1/contracts/requests/{requestId}/deposit/sepay-link", requestId))
        .andExpect(status().isOk());

    mockMvc
        .perform(post("/api/v1/contracts/requests/{requestId}/deposit/sepay/mock-pay", requestId))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/v1/contracts/requests/{requestId}/deposit/vnpay-url", requestId)
                .param("mobileClient", "true"))
        .andExpect(status().isOk());

    mockMvc
        .perform(post("/api/v1/contracts/requests/{requestId}/deposit/cancel-order", requestId))
        .andExpect(status().isOk());

    MockMultipartFile receipt =
        new MockMultipartFile(
            "file", "receipt.pdf", MediaType.APPLICATION_PDF_VALUE, "%PDF-14".getBytes());
    mockMvc
        .perform(get("/api/v1/contracts/requests/{requestId}/deposit/receipt", requestId))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.APPLICATION_PDF))
        .andExpect(content().bytes("%PDF-14".getBytes()));

    verify(workflow).getDepositPolicy(managerId);
    verify(workflow).createDepositSepayLink(managerId, requestId);
    verify(workflow).mockConfirmDepositSepayPayment(managerId, requestId);
    verify(workflow).createDepositVnPayLink(managerId, requestId, "127.0.0.1", true);
    verify(workflow).cancelUnpaidDepositOrder(managerId, requestId);
    verify(workflow).openDepositReceipt(managerId, requestId);
  }
}
