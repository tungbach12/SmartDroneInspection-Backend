package com.smartdroneinspection.contracts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetCategory;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.repository.AssetCategoryRepository;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.service.PaymentDueExpiryService;
import com.smartdroneinspection.contracts.service.PaymentReminderService;
import com.smartdroneinspection.inspections.domain.InspectionReport;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.repository.InspectionReportRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration coverage for the customer payment deadline and the payment notice/receipt endpoint.
 *
 * <p>Both behaviours are driven entirely from persisted state, so they are only meaningful against
 * a real database and a real security filter chain. These cases exist because the corresponding
 * Report 5 entries (WF3-026 and WF3-027) were recorded as Pending while only the unit layer ran.
 */
@SpringBootTest(
    properties = {
      "app.payment.mock-enabled=true",
      "app.payment.sepay.enabled=true",
      "app.payment.sepay.api-key=test-sepay-api-key",
      "app.payment.sepay.account-number=07723264801",
      "app.payment.sepay.bank-name=MBBank",
      "app.payment.sepay.account-holder=SMARTDRONE"
    })
@Import(TestcontainersConfiguration.class)
class PaymentDueAndDocumentApiIntegrationTest {

  @Autowired WebApplicationContext webApplicationContext;
  @Autowired ObjectMapper objectMapper;
  @Autowired UserRepository users;
  @Autowired AssetCategoryRepository categories;
  @Autowired AssetRepository assets;
  @Autowired DroneRepository drones;
  @Autowired ServiceRequestOccurrenceRepository occurrences;
  @Autowired InspectionRepository inspections;
  @Autowired InspectionReportRepository reports;
  @Autowired PaymentDueExpiryService paymentDueExpiryService;
  @Autowired PaymentReminderService paymentReminders;
  @Autowired JdbcTemplate jdbcTemplate;

  private MockMvc mockMvc;

  private UUID adminUserId;
  private UUID managerUserId;
  private UUID customerUserId;
  private UUID foreignCustomerUserId;
  private UUID inspectorUserId;
  private UUID droneId;
  private UUID assetId;

  private Map<String, String> transferProof() {
    return Map.of(
        "bank",
        "Test Bank",
        "accountNumber",
        "00112233",
        "holder",
        "Test Customer",
        "mediaType",
        "application/pdf",
        "content",
        "JVBERi0xLjQKJSVFT0YK",
        "transferredAt",
        java.time.Instant.now().toString());
  }

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();

    jdbcTemplate.execute("DELETE FROM notifications");
    jdbcTemplate.execute("DELETE FROM inspection_finance_settings");
    jdbcTemplate.execute("DELETE FROM service_refunds");
    jdbcTemplate.execute("DELETE FROM finance_transfer_proofs");
    jdbcTemplate.execute("DELETE FROM finance_references");
    jdbcTemplate.execute("DELETE FROM service_request_occurrences");
    jdbcTemplate.execute("DELETE FROM service_requests");
    jdbcTemplate.execute("DELETE FROM service_request_quotes");

    adminUserId =
        createUser(UserRole.ADMIN, "admin." + UUID.randomUUID() + "@platform.internal", "Admin");
    managerUserId =
        createUser(UserRole.MANAGER, "manager." + UUID.randomUUID() + "@platform.internal", "Mgr");
    customerUserId = createUser(UserRole.CUSTOMER, "c." + UUID.randomUUID() + "@due.test", "Cust");
    foreignCustomerUserId =
        createUser(UserRole.CUSTOMER, "foreign." + UUID.randomUUID() + "@due.test", "Other Cust");
    inspectorUserId =
        createUser(UserRole.INSPECTOR, "i." + UUID.randomUUID() + "@partner.test", "Pilot");

    jdbcTemplate.update(
        "INSERT INTO inspector_profiles (user_id, pilot_license_number, pilot_license_class, pilot_license_expires_at, pilot_license_file_key, payout_bank_name, payout_bank_account_number, payout_bank_account_holder) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        inspectorUserId,
        "VN-UAV-PILOT-2026",
        "CLASS_B",
        java.sql.Timestamp.from(Instant.now().plus(365, ChronoUnit.DAYS)),
        "licenses/pilot-cert.pdf",
        "Vietcombank",
        "0123456789",
        "PILOT TEST");

    silently(
        () ->
            mockMvc
                .perform(
                    post("/api/v1/contracts/partners/inspectors")
                        .with(principal(managerUserId, "MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            objectMapper.writeValueAsString(
                                Map.of("inspectorUserId", inspectorUserId))))
                .andExpect(status().isCreated()));

    Drone drone =
        drones.saveAndFlush(
            Drone.createInspectorOwned(
                inspectorUserId,
                "DJI-M350-" + UUID.randomUUID().toString().substring(0, 8),
                "Matrice 350 RTK",
                "DJI",
                "REG-VN-350",
                "drones/registration.pdf",
                Instant.now().plus(365, ChronoUnit.DAYS)));
    droneId = drone.getId();

    silently(
        () ->
            mockMvc
                .perform(
                    post("/api/v1/contracts/partners/drones")
                        .with(principal(managerUserId, "MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("droneId", droneId))))
                .andExpect(status().isCreated()));

    AssetCategory category =
        categories.saveAndFlush(
            new AssetCategory(
                "cat-" + UUID.randomUUID().toString().substring(0, 8),
                "Bridges & Overpasses",
                "Civil infrastructure bridge category",
                true));

    Asset asset =
        assets.saveAndFlush(
            new Asset(
                customerUserId,
                category.getId(),
                "BR-DUE-" + UUID.randomUUID().toString().substring(0, 8),
                "Tòa tháp văn phòng Sunrise Tower",
                "Steel arch bridge",
                "{\"latitude\":10.7712,\"longitude\":106.7082,\"city\":\"Ho Chi Minh City\"}",
                null,
                null,
                null,
                List.of("Girder G1", "Pier 1"),
                customerUserId));
    assetId = asset.getId();
  }

  @Test
  void concurrentScansAndAdvanceConfirmationKeepDebtSeparate() throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID id = occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    assignAndSeedPublishedReport(requestId, id);
    acceptReport(requestId, id);
    var zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
    var due = java.time.LocalDate.now(zone).minusDays(8);
    jdbcTemplate.update(
        "update service_payments set payment_due_at=? where occurrence_id=?",
        java.sql.Timestamp.from(due.atTime(23, 59).atZone(zone).toInstant()),
        id);
    var at = due.plusDays(1).atTime(8, 15).atZone(zone).toInstant();
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var one = pool.submit(() -> paymentDueExpiryService.runOnce(at));
      var two = pool.submit(() -> paymentDueExpiryService.runOnce(at));
      assertThat(one.get().overdueNotified() + two.get().overdueNotified()).isEqualTo(1);
    }
    var base = "/api/v1/contracts/requests/" + requestId + "/occurrences/" + id;
    var plan =
        objectMapper.writeValueAsString(
            Map.of(
                "plan",
                "Check receipt",
                "owner",
                "Mai",
                "nextReview",
                java.time.LocalDate.now(zone).plusDays(2).toString()));
    mockMvc
        .perform(
            post(base + "/collection")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(plan))
        .andExpect(status().isConflict());
    mockMvc
        .perform(
            post(base + "/collection")
                .with(principal(adminUserId, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(plan))
        .andExpect(status().isForbidden());
    var qr =
        mockMvc
            .perform(
                post(base + "/sepay/create-payout-link").with(principal(managerUserId, "MANAGER")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long code = objectMapper.readTree(qr).at("/data/orderCode").longValue();
    mockMvc
        .perform(get(base + "/collection").with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.advanceStatus").value("PENDING"))
        .andExpect(jsonPath("$.data.orderCode").value("SDIPAY" + code));
    paymentDueExpiryService.runOnce(at.plus(Duration.ofDays(2)));
    var payload =
        Map.of(
            "id",
            811707,
            "accountNumber",
            "07723264801",
            "transferType",
            "out",
            "transferAmount",
            9350000,
            "content",
            "SDIPAY" + code,
            "referenceCode",
            "MF4-ADVANCE-811707");
    mockMvc
        .perform(
            post("/api/v1/webhooks/sepay")
                .header("Authorization", "Apikey test-sepay-api-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload)))
        .andExpect(status().isOk());
    paymentDueExpiryService.runOnce(at.plus(Duration.ofDays(6)));
    mockMvc
        .perform(get(base + "/collection").with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.advanceStatus").value("NONE"));
    var alerts =
        jdbcTemplate.queryForList(
            "select body from notifications where event_type='INSPECTOR_ADVANCE_REMINDER' and recipient_user_id=?",
            String.class,
            managerUserId);
    assertThat(alerts).hasSize(2).anyMatch(body -> body.contains("SDIPAY" + code));
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from notifications where event_type='PAYMENT_OVERDUE' and recipient_user_id=?",
                Integer.class,
                managerUserId))
        .isEqualTo(3);
  }

  @Test
  void milestonesAreScopedAndPlanSurvivesPayment() throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID id = occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    assignAndSeedPublishedReport(requestId, id);
    acceptReport(requestId, id);
    var zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
    var due = java.time.LocalDate.now(zone).minusDays(31).atTime(23, 59).atZone(zone);
    jdbcTemplate.update(
        "update service_payments set payment_due_at=? where occurrence_id=?",
        java.sql.Timestamp.from(due.toInstant()),
        id);
    for (int day : new int[] {1, 2, 3, 7, 15, 30, 31}) {
      var at = due.plusDays(day).toLocalDate().atTime(8, 15).atZone(zone).toInstant();
      assertThat(paymentDueExpiryService.runOnce(at.minusSeconds(1)).overdueNotified()).isZero();
      assertThat(paymentDueExpiryService.runOnce(at).overdueNotified())
          .isEqualTo(day == 2 || day == 31 ? 0 : 1);
      assertThat(paymentDueExpiryService.runOnce(at).overdueNotified()).isZero();
    }
    String count = "select count(*) from notifications where event_type=? and recipient_user_id=?";
    assertThat(jdbcTemplate.queryForObject(count, Integer.class, "PAYMENT_OVERDUE", customerUserId))
        .isEqualTo(2);
    assertThat(jdbcTemplate.queryForObject(count, Integer.class, "PAYMENT_OVERDUE", managerUserId))
        .isEqualTo(5);
    assertThat(jdbcTemplate.queryForObject(count, Integer.class, "PAYMENT_OVERDUE", adminUserId))
        .isEqualTo(2);
    assertThat(
            jdbcTemplate.queryForObject(
                count, Integer.class, "INSPECTOR_ADVANCE_REMINDER", managerUserId))
        .isEqualTo(5);
    assertThat(
            jdbcTemplate.queryForObject(
                count, Integer.class, "INSPECTOR_ADVANCE_REMINDER", customerUserId))
        .isZero();
    var base = "/api/v1/contracts/requests/" + requestId + "/occurrences/" + id;
    mockMvc
        .perform(get(base + "/collection").with(principal(customerUserId, "CUSTOMER")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            post(base + "/collection")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "plan",
                            "Check receipt",
                            "owner",
                            "Mai",
                            "nextReview",
                            java.time.LocalDate.now(zone).plusDays(2).toString()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.manualReconciliation").value(true))
        .andExpect(jsonPath("$.data.history[0].plan").value("Check receipt"))
        .andExpect(jsonPath("$.data.history[1].manual").value(true));
    mockMvc
        .perform(
            post(base + "/confirm-payment")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("paymentReference", "TXN-MILESTONE", "amount", 7700000))))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(base + "/collection").with(principal(adminUserId, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.daysOverdue").value(0))
        .andExpect(jsonPath("$.data.history[0].plan").value("Check receipt"));
  }

  @Test
  void repeatedScansCreateOneCustomerNotificationPerMilestone() throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID id = occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    UUID inspectionId = assignAndSeedPublishedReport(requestId, id);
    acceptReport(requestId, id);
    var zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
    var due = occurrences.findById(id).orElseThrow().getPaymentDueAt().atZone(zone).toLocalDate();
    for (int days : new int[] {3, 2, 1, 0}) {
      var at = due.minusDays(days).atTime(days == 0 ? 0 : 8, days == 0 ? 0 : 15);
      var clock = java.time.Clock.fixed(at.atZone(zone).toInstant(), zone);
      paymentReminders.scanWithClock(clock);
      paymentReminders.scanWithClock(clock);
    }
    paymentReminders.scanWithClock(
        java.time.Clock.fixed(due.atTime(8, 15).atZone(zone).toInstant(), zone));
    var rows =
        jdbcTemplate.queryForList(
            "select recipient_user_id, target_path, body from notifications where event_type = 'PAYMENT_REMINDER'");
    assertThat(rows)
        .hasSize(3)
        .allSatisfy(
            row -> {
              assertThat(row.get("recipient_user_id")).isEqualTo(customerUserId);
              assertThat(row.get("target_path"))
                  .isEqualTo("/client/inspections/" + inspectionId + "/settlement");
              assertThat(row.get("body").toString()).contains("7,700,000 VND");
            });
    assertThat(occurrences.findById(id).orElseThrow().getPaymentOverdueNotifiedAt()).isNull();
  }

  @Test
  @DisplayName("A revised quote drives settlement amounts, the deadline, and notice/receipt PDFs")
  void acceptanceStampsDeadlineAndPaymentDocumentSwitchesFromNoticeToReceipt() throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID occurrenceId =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    UUID inspectionId = assignAndSeedPublishedReport(requestId, occurrenceId);

    ServiceRequestOccurrence beforeAccept = occurrences.findById(occurrenceId).orElseThrow();
    assertThat(beforeAccept.getPaymentDueAt()).isNull();
    assertThat(beforeAccept.getTotalPrice()).isEqualByComparingTo("11000000");
    assertThat(beforeAccept.getDepositAmount()).isEqualByComparingTo("3300000");
    assertThat(beforeAccept.getRemainingBalanceDue()).isEqualByComparingTo("7700000");

    // The notice does not exist before the customer accepts the published report.
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                .with(principal(customerUserId, "CUSTOMER")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PAYMENT_DOCUMENT_NOT_AVAILABLE"));

    acceptReport(requestId, occurrenceId);

    ServiceRequestOccurrence accepted = occurrences.findById(occurrenceId).orElseThrow();
    assertThat(accepted.getPaymentStatus()).isEqualTo(OccurrencePaymentStatus.PAYMENT_DUE);
    assertThat(accepted.getPaymentDueAt()).isNotNull();
    assertThat(accepted.getPaymentOverdueNotifiedAt()).isNull();
    // Default configured window is 7 days from acceptance.
    Instant expectedDue = Instant.now().plus(Duration.ofDays(7));
    assertThat(Duration.between(expectedDue, accepted.getPaymentDueAt()).abs())
        .isLessThan(Duration.ofMinutes(5));

    // The owning customer receives a notice PDF once the report is accepted but unpaid.
    byte[] notice =
        mockMvc
            .perform(
                get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                    .with(principal(customerUserId, "CUSTOMER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(pdfText(notice))
        .contains("Payment notice", "Amount due", "7.700.000 VND", "Payment due by")
        .contains("11.000.000 VND", "3.300.000 VND", "Tòa tháp văn phòng Sunrise Tower")
        .doesNotContain("9.000.000 VND", "VAT rate", "VAT amount");

    // A customer from another organization is scoped out.
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                .with(principal(foreignCustomerUserId, "CUSTOMER")))
        .andExpect(status().isNotFound());

    UUID unassignedInspector =
        createUser(UserRole.INSPECTOR, "other." + UUID.randomUUID() + "@due.test", "Other Pilot");
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                .with(principal(unassignedInspector, "INSPECTOR")))
        .andExpect(status().isNotFound());

    // A manager may read the same document for review.
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                .with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk());

    // The overdue scan does nothing while the deadline has not passed.
    PaymentDueExpiryService.Summary earlyScan = paymentDueExpiryService.runOnce(Instant.now());
    assertThat(earlyScan.overdueNotified()).isZero();

    // Past the deadline the scan raises exactly one event and stamps the occurrence.
    PaymentDueExpiryService.Summary lateScan =
        paymentDueExpiryService.runOnce(
            accepted
                .getPaymentDueAt()
                .atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .plusDays(1)
                .withHour(9)
                .toInstant());
    assertThat(lateScan.overdueNotified()).isEqualTo(1);
    assertThat(occurrences.findById(occurrenceId).orElseThrow().getPaymentOverdueNotifiedAt())
        .isNotNull();

    // No reminder is scheduled on the second overdue day.
    PaymentDueExpiryService.Summary repeatScan =
        paymentDueExpiryService.runOnce(accepted.getPaymentDueAt().plus(Duration.ofDays(2)));
    assertThat(repeatScan.overdueNotified()).isZero();

    // Overdue never revokes access to the deliverable or changes the payment state.
    mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                .with(principal(customerUserId, "CUSTOMER")))
        .andExpect(status().isOk());
    assertThat(occurrences.findById(occurrenceId).orElseThrow().getPaymentStatus())
        .isEqualTo(OccurrencePaymentStatus.PAYMENT_DUE);

    // After verified payment the same endpoint returns a receipt instead of a notice.
    mockMvc
        .perform(
            post(
                    "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/confirm-payment",
                    requestId,
                    occurrenceId)
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("paymentReference", "TXN-DUE-1", "amount", 7700000))))
        .andExpect(status().isOk());

    ServiceRequestOccurrence paid = occurrences.findById(occurrenceId).orElseThrow();
    assertThat(paid.getPaymentStatus()).isEqualTo(OccurrencePaymentStatus.PAID);

    byte[] receipt =
        mockMvc
            .perform(
                get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                    .with(principal(customerUserId, "CUSTOMER")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(pdfText(receipt))
        .contains("Payment receipt", "Total paid", "11.000.000 VND", "PAID", "Paid at (ICT)")
        .contains("Deposit paid", "3.300.000 VND", "Final payment", "7.700.000 VND")
        .doesNotContain("9.000.000 VND", "Payment due by", "VAT rate", "VAT amount");
  }

  @Test
  @DisplayName(
      "An Admin's 25% deposit stays consistent across all four roles after quote acceptance")
  void configuredDepositStaysConsistentAcrossRoles() throws Exception {
    updateFinance(adminUserId, "ADMIN", 25).andExpect(status().isOk());
    updateFinance(managerUserId, "MANAGER", 30).andExpect(status().isForbidden());
    assertConfiguredDepositRate(25);

    UUID requestId = createRequestWithAcceptedRevisedQuote(8_000_000);
    UUID occurrenceId =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();

    // Change the default after quote acceptance but before collecting the deposit.
    updateFinance(adminUserId, "ADMIN", 30).andExpect(status().isOk());
    assertConfiguredDepositRate(30);
    UUID inspectionId = assignAndSeedPublishedReport(requestId, occurrenceId);
    acceptReport(requestId, occurrenceId);

    assertSettlementAmounts(inspectionId, customerUserId, "CUSTOMER", "PAYMENT_DUE")
        .andExpect(jsonPath("$.data.inspectorNetPayout").doesNotExist())
        .andExpect(jsonPath("$.data.inspectorBankAccountNumber").doesNotExist());
    assertThat(readPaymentDocument(inspectionId, customerUserId, "CUSTOMER"))
        .contains("Payment notice", "8.000.000 VND", "2.000.000 VND", "6.000.000 VND");

    recordPayout(requestId, occurrenceId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CUSTOMER_PAYMENT_REQUIRED"))
        .andExpect(
            jsonPath("$.detail")
                .value("Customer must pay the outstanding balance before Inspector payout."));
    confirmSettlement(requestId, occurrenceId, 8_000_000)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PAYMENT_AMOUNT_MISMATCH"));
    assertSettlementAmounts(inspectionId, managerUserId, "MANAGER", "PAYMENT_DUE");
    confirmSettlement(requestId, occurrenceId, 6_000_000).andExpect(status().isOk());
    assertSettlementAmounts(inspectionId, inspectorUserId, "INSPECTOR", "PAID")
        .andExpect(jsonPath("$.data.payoutStatus").value("ELIGIBLE"));
    recordPayout(requestId, occurrenceId).andExpect(status().isOk());

    assertSettlementAmounts(inspectionId, adminUserId, "ADMIN", "PAID");
    assertSettlementAmounts(inspectionId, customerUserId, "CUSTOMER", "PAID")
        .andExpect(jsonPath("$.data.payoutStatus").doesNotExist())
        .andExpect(jsonPath("$.data.payoutReference").doesNotExist());
    assertSettlementAmounts(inspectionId, managerUserId, "MANAGER", "PAID")
        .andExpect(jsonPath("$.data.payoutStatus").value("PAID"))
        .andExpect(jsonPath("$.data.inspectorNetPayout").value(6_800_000));
    assertSettlementAmounts(inspectionId, inspectorUserId, "INSPECTOR", "PAID")
        .andExpect(jsonPath("$.data.payoutStatus").value("PAID"))
        .andExpect(jsonPath("$.data.inspectorNetPayout").value(6_800_000));
    assertThat(readPaymentDocument(inspectionId, customerUserId, "CUSTOMER"))
        .contains(
            "Payment receipt", "Total paid", "8.000.000 VND", "2.000.000 VND", "6.000.000 VND");
  }

  private ResultActions assertSettlementAmounts(
      UUID inspectionId, UUID userId, String role, String paymentStatus) throws Exception {
    return mockMvc
        .perform(
            get("/api/v1/inspections/{id}/report/payment-status", inspectionId)
                .with(principal(userId, role)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.paymentStatus").value(paymentStatus))
        .andExpect(jsonPath("$.data.amount").value(8_000_000))
        .andExpect(jsonPath("$.data.depositRate").value(25.0))
        .andExpect(jsonPath("$.data.depositAmount").value(2_000_000))
        .andExpect(jsonPath("$.data.depositStatus").value("PAID"))
        .andExpect(jsonPath("$.data.balanceAmount").value(6_000_000));
  }

  private ResultActions confirmSettlement(UUID requestId, UUID occurrenceId, long amount)
      throws Exception {
    return mockMvc.perform(
        post(
                "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/confirm-payment",
                requestId,
                occurrenceId)
            .with(principal(managerUserId, "MANAGER"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                objectMapper.writeValueAsString(
                    Map.of("paymentReference", "SETTLEMENT-25", "amount", amount))));
  }

  private ResultActions recordPayout(UUID requestId, UUID occurrenceId) throws Exception {
    return mockMvc.perform(
        post(
                "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/record-payout",
                requestId,
                occurrenceId)
            .with(principal(managerUserId, "MANAGER"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                objectMapper.writeValueAsString(
                    Map.of("proof", transferProof(), "payoutReference", "PAYOUT-25"))));
  }

  private String readPaymentDocument(UUID inspectionId, UUID userId, String role) throws Exception {
    return pdfText(
        mockMvc
            .perform(
                get("/api/v1/inspections/{id}/report/payment-document", inspectionId)
                    .with(principal(userId, role)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray());
  }

  private static String pdfText(byte[] bytes) throws Exception {
    try (var pdf = PDDocument.load(bytes)) {
      return new PDFTextStripper().getText(pdf);
    }
  }

  private UUID createRequestWithAcceptedRevisedQuote(long acceptedPrice) throws Exception {
    return createRequestWithAcceptedRevisedQuote(acceptedPrice, 20);
  }

  private UUID createRequestWithAcceptedRevisedQuote(long acceptedPrice, long daysFromNow)
      throws Exception {
    ZoneId utc = ZoneId.of("UTC");
    LocalDate requestDate = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(daysFromNow);
    Instant start = requestDate.atTime(9, 0).atZone(utc).toInstant();
    Instant end = start.plus(2, ChronoUnit.HOURS);

    String createResp =
        mockMvc
            .perform(
                post("/api/v1/contracts/requests")
                    .with(principal(customerUserId, "CUSTOMER"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of(
                                "assetId",
                                assetId,
                                "description",
                                "Payment due E2E",
                                "requestedFrom",
                                requestDate,
                                "requestedUntil",
                                requestDate,
                                "timezone",
                                "UTC",
                                "requestType",
                                "ONE_TIME"))))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID requestId =
        UUID.fromString(objectMapper.readTree(createResp).at("/data/id").stringValue());

    mockMvc
        .perform(
            post("/api/v1/contracts/requests/{requestId}/claim", requestId)
                .with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk());

    var original =
        mockMvc
            .perform(
                post("/api/v1/contracts/requests/{requestId}/quotes", requestId)
                    .with(principal(managerUserId, "MANAGER"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(quoteBody(start, end, 9_000_000)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.currentQuote.pricePerOccurrenceVnd").value(9_000_000))
            .andReturn()
            .getResponse();
    long originalVersion =
        objectMapper
            .readTree(original.getContentAsString())
            .at("/data/currentQuote/rowVersion")
            .asLong();

    var revised =
        mockMvc
            .perform(
                put("/api/v1/contracts/requests/{requestId}/quote", requestId)
                    .with(principal(managerUserId, "MANAGER"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(quoteBody(start, end, acceptedPrice)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.currentQuote.pricePerOccurrenceVnd").value(acceptedPrice))
            .andReturn()
            .getResponse();
    long revisedVersion =
        objectMapper
            .readTree(revised.getContentAsString())
            .at("/data/currentQuote/rowVersion")
            .asLong();
    assertThat(revisedVersion).isGreaterThan(originalVersion);

    acceptQuote(requestId, originalVersion)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("QUOTE_STALE"));
    assertThat(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).isEmpty();

    acceptQuote(requestId, revisedVersion)
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.acceptedTermsSnapshot.pricePerOccurrenceVnd").value(acceptedPrice));
    mockMvc
        .perform(
            put("/api/v1/contracts/requests/{requestId}/quote", requestId)
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(quoteBody(start, end, 12_000_000)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("QUOTE_LOCKED"));

    return requestId;
  }

  private String quoteBody(Instant start, Instant end, long price) {
    return objectMapper.writeValueAsString(
        Map.of(
            "firstOccurrenceStartAt", start,
            "firstOccurrenceEndAt", end,
            "inspectorId", inspectorUserId,
            "droneId", droneId,
            "pricePerOccurrenceVnd", price));
  }

  private ResultActions acceptQuote(UUID requestId, long version) throws Exception {
    return mockMvc.perform(
        post("/api/v1/contracts/requests/{requestId}/accept", requestId)
            .with(principal(customerUserId, "CUSTOMER"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("quoteRowVersion", version))));
  }

  private UUID assignAndSeedPublishedReport(UUID requestId, UUID occurrenceId) throws Exception {
    Instant start =
        occurrences.findById(occurrenceId).orElseThrow().getPlannedStartAt() != null
            ? occurrences.findById(occurrenceId).orElseThrow().getPlannedStartAt()
            : Instant.now().plus(20, ChronoUnit.DAYS);
    Instant end = start.plus(2, ChronoUnit.HOURS);

    byte[] docxBytes = new byte[] {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00};
    mockMvc
        .perform(
            multipart(
                    "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/signed-contract",
                    requestId,
                    occurrenceId)
                .file(
                    new MockMultipartFile(
                        "file",
                        "occurrence-contract.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        docxBytes))
                .with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk());

    assignOccurrence(requestId, occurrenceId, start, end)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DEPOSIT_REQUIRED"));

    mockMvc
        .perform(
            post("/api/v1/contracts/requests/{requestId}/deposit/sepay-link", requestId)
                .with(principal(customerUserId, "CUSTOMER")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post("/api/v1/contracts/requests/{requestId}/deposit/sepay/mock-pay", requestId)
                .with(principal(customerUserId, "CUSTOMER")))
        .andExpect(status().isOk());

    String assignResp =
        assignOccurrence(requestId, occurrenceId, start, end)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID inspectionId =
        UUID.fromString(
            objectMapper.readTree(assignResp).at("/data/occurrences/0/inspectionId").stringValue());

    // This suite exercises what happens after publication. Set up that state without
    // depending on field-permit, evidence upload, or report-authoring flows.
    InspectionReport report = new InspectionReport(inspectionId, 1, "Payment PDF fixture");
    report.publish(managerUserId, inspectorUserId);
    reports.saveAndFlush(report);
    var inspection = inspections.findById(inspectionId).orElseThrow();
    inspection.acceptAssignment(inspectorUserId);
    inspection.moveTo(InspectionStatus.IN_PROGRESS);
    inspection.completeFieldSession();
    inspection.markReportPublished();
    inspections.saveAndFlush(inspection);
    return inspectionId;
  }

  private ResultActions assignOccurrence(
      UUID requestId, UUID occurrenceId, Instant start, Instant end) throws Exception {
    return mockMvc.perform(
        post(
                "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/assign",
                requestId,
                occurrenceId)
            .with(principal(managerUserId, "MANAGER"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                objectMapper.writeValueAsString(
                    Map.of(
                        "plannedStartAt", start,
                        "plannedEndAt", end,
                        "inspectorId", inspectorUserId,
                        "droneId", droneId))));
  }

  private void acceptReport(UUID requestId, UUID occurrenceId) throws Exception {
    UUID versionId =
        UUID.fromString(
            jdbcTemplate.queryForObject(
                "select id::text from inspection_reports where inspection_id = (select inspection_id from service_request_occurrences where id = ?::uuid) order by version_no desc limit 1",
                String.class,
                occurrenceId.toString()));
    mockMvc
        .perform(
            post(
                    "/api/v1/contracts/requests/{requestId}/occurrences/{occurrenceId}/accept-report",
                    requestId,
                    occurrenceId)
                .with(principal(customerUserId, "CUSTOMER"))
                .param("reportVersionId", versionId.toString()))
        .andExpect(status().isOk());
  }

  @Test
  void blocksAdvanceBeforeDeadlineAndAllowsOrdinaryPayoutAfterOnTimePayment() throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID occurrenceId =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    assignAndSeedPublishedReport(requestId, occurrenceId);
    acceptReport(requestId, occurrenceId);
    String base = "/api/v1/contracts/requests/" + requestId + "/occurrences/" + occurrenceId;
    String advance =
        """
        {"amount":4000000,"payoutReference":"BANK-NO-ADV","reason":"Platform funds","proof":{"transferredAt":"2026-01-01T00:00:00Z","mediaType":"application/pdf","content":"JVBERi0xLjQKJSVFT0YK"}}
        """;
    assertThat(occurrences.findById(occurrenceId).orElseThrow().getPaymentDueAt())
        .isAfter(Instant.now());
    mockMvc
        .perform(get(base + "/finance").with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.paymentOverdue").value(false));
    mockMvc
        .perform(
            post(base + "/payout-advance")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(advance))
        .andExpect(status().isConflict())
        .andExpect(
            jsonPath("$.detail")
                .value("Customer payment must be overdue before recording an Inspector advance"));
    mockMvc
        .perform(
            post(base + "/confirm-payment")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"paymentReference\":\"BANK-CUST-ON-TIME\",\"amount\":7700000}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(base + "/record-payout")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "proof", transferProof(), "payoutReference", "BANK-REGULAR-PAYOUT"))))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(base + "/finance").with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.payout.advance").doesNotExist())
        .andExpect(jsonPath("$.data.payout.finalPayoutAmount").value(9350000));
  }

  @Test
  void rejectsPartialAdvanceWithoutChangingCustomerInvoiceOrInspectorPayout() throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID occurrenceId =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    assignAndSeedPublishedReport(requestId, occurrenceId);
    acceptReport(requestId, occurrenceId);
    makePaymentOverdue(occurrenceId);
    String base = "/api/v1/contracts/requests/" + requestId + "/occurrences/" + occurrenceId;
    String advance =
        """
        {"amount":4000000,"payoutReference":"BANK-ADV-1","reason":"Platform funds","proof":{"transferredAt":"2026-01-01T00:00:00Z","mediaType":"application/pdf","content":"JVBERi0xLjQKJSVFT0YK"}}
        """;
    mockMvc
        .perform(
            post(base + "/payout-advance")
                .with(principal(customerUserId, "CUSTOMER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(advance))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            post(base + "/payout-advance")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(advance))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("Advance must equal the full Inspector net payout"));
    mockMvc
        .perform(get(base + "/finance").with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.paymentStatus").value("PAYMENT_DUE"))
        .andExpect(jsonPath("$.data.paymentOverdue").value(true))
        .andExpect(jsonPath("$.data.payout.advance").doesNotExist())
        .andExpect(jsonPath("$.data.payout.finalPayoutAmount").doesNotExist());
  }

  @Test
  void fullAdvanceDoesNotCreateAnotherPayoutAfterCustomerSettles() throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID occurrenceId =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    assignAndSeedPublishedReport(requestId, occurrenceId);
    String base = "/api/v1/contracts/requests/" + requestId + "/occurrences/" + occurrenceId;
    String advance =
        """
        {"amount":9350000,"payoutReference":"BANK-ADV-FULL","reason":"Platform funds","proof":{"transferredAt":"2026-01-01T00:00:00Z","mediaType":"application/pdf","content":"JVBERi0xLjQKJSVFT0YK"}}
        """;
    mockMvc
        .perform(
            post(base + "/payout-advance")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(advance))
        .andExpect(status().isConflict());
    acceptReport(requestId, occurrenceId);
    makePaymentOverdue(occurrenceId);
    mockMvc
        .perform(
            post(base + "/payout-advance")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(advance.replace("9350000", "9350001")))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            post(base + "/payout-advance")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(advance))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.paymentStatus").value("PAYMENT_DUE"))
        .andExpect(jsonPath("$.data.payoutStatus").value("PAID"))
        .andExpect(jsonPath("$.data.payout.finalPayoutAmount").value(9350000))
        .andExpect(jsonPath("$.data.payout.advance.recoveredAmount").value(0))
        .andExpect(jsonPath("$.data.payout.advance.remainingToPay").value(0));
    assertRevenueAfterAdvance(0, 3300000);
    mockMvc
        .perform(get(base + "/finance").with(principal(customerUserId, "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.payout").doesNotExist());
    mockMvc
        .perform(
            post(base + "/confirm-payment")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"paymentReference\":\"BANK-CUST-FULL\",\"amount\":7700000}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(base + "/record-payout")
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("proof", transferProof(), "payoutReference", "BANK-SECOND"))))
        .andExpect(status().isConflict());
    mockMvc
        .perform(get(base + "/finance").with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.payout.reference").value("BANK-ADV-FULL"))
        .andExpect(jsonPath("$.data.payout.advance.recoveredAmount").value(9350000))
        .andExpect(jsonPath("$.data.payout.advance.finalTransferAmount").value(0));
    assertRevenueAfterAdvance(7700000, 11000000);
    mockMvc
        .perform(
            get("/api/v1/contracts/requests/finance-history/customer")
                .with(principal(customerUserId, "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.contractDeposits[0].amount").value(3300000))
        .andExpect(jsonPath("$.data.content[0].amount").value(7700000));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT safe_metadata->>'detail' FROM audit_events WHERE action = 'PAYMENT_SETTLED' AND aggregate_id = ?",
                String.class,
                occurrenceId))
        .contains("amount=7700000");
  }

  private void assertRevenueAfterAdvance(int settlement, int collected) throws Exception {
    mockMvc
        .perform(
            get("/api/v1/contracts/requests/finance-history/manager")
                .param("scope", "REVENUE")
                .with(principal(managerUserId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.summary.totalDepositCollected").value(3300000))
        .andExpect(jsonPath("$.data.summary.totalSettlementCollected").value(settlement))
        .andExpect(jsonPath("$.data.summary.totalCustomerPaid").value(collected))
        .andExpect(jsonPath("$.data.summary.paidInspectorPayout").value(9350000));
  }

  private void makePaymentOverdue(UUID occurrenceId) {
    assertThat(
            jdbcTemplate.update(
                "UPDATE service_payments SET payment_due_at = now() - interval '1 hour' WHERE occurrence_id = ?",
                occurrenceId))
        .isEqualTo(1);
  }

  @Test
  void adminPaymentTermAppliesToNewAcceptancesAndKeepsExistingDeadlines() throws Exception {
    configureFinance();
    mockMvc
        .perform(
            get("/api/v1/contracts/admin/finance-settings").with(principal(adminUserId, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.paymentDueDays").value(7));

    UUID firstRequest = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID first =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(firstRequest).getFirst().getId();
    assignAndSeedPublishedReport(firstRequest, first);
    acceptReport(firstRequest, first);
    var firstInvoice = occurrences.findById(first).orElseThrow();
    Instant originalDeadline = firstInvoice.getPaymentDueAt();
    assertThat(Duration.between(firstInvoice.getReportAcceptedAt(), originalDeadline))
        .isEqualTo(Duration.ofDays(7));

    var settingsPath = "/api/v1/contracts/admin/finance-settings";
    var newTerms =
        """
        {"commissionRate":15,"paymentDueDays":12}
        """;
    mockMvc
        .perform(
            put(settingsPath)
                .with(principal(managerUserId, "MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(newTerms))
        .andExpect(status().isForbidden());
    for (String invalid : List.of("0", "366", "7.5")) {
      mockMvc
          .perform(
              put(settingsPath)
                  .with(principal(adminUserId, "ADMIN"))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"commissionRate\":15,\"paymentDueDays\":" + invalid + "}"))
          .andExpect(status().isBadRequest());
    }
    mockMvc
        .perform(
            put(settingsPath)
                .with(principal(adminUserId, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(newTerms))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.paymentDueDays").value(12));
    configureFinance(); // Updating rates without specifying the term keeps the saved term.
    mockMvc
        .perform(get(settingsPath).with(principal(adminUserId, "ADMIN")))
        .andExpect(jsonPath("$.data.paymentDueDays").value(12));

    UUID secondRequest = createRequestWithAcceptedRevisedQuote(11_000_000, 21);
    UUID second =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(secondRequest).getFirst().getId();
    assignAndSeedPublishedReport(secondRequest, second);
    acceptReport(secondRequest, second);
    var secondInvoice = occurrences.findById(second).orElseThrow();
    assertThat(
            Duration.between(secondInvoice.getReportAcceptedAt(), secondInvoice.getPaymentDueAt()))
        .isEqualTo(Duration.ofDays(12));
    assertThat(occurrences.findById(first).orElseThrow().getPaymentDueAt())
        .isEqualTo(originalDeadline);
  }

  private void assertConfiguredDepositRate(int depositRate) throws Exception {
    mockMvc
        .perform(
            get("/api/v1/contracts/admin/finance-settings").with(principal(adminUserId, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.depositRate").value((double) depositRate));
  }

  private ResultActions updateFinance(UUID userId, String role, int depositRate) throws Exception {
    return mockMvc.perform(
        put("/api/v1/contracts/admin/finance-settings")
            .with(principal(userId, role))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                objectMapper.writeValueAsString(
                    Map.of("commissionRate", 15, "depositRate", depositRate))));
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"before", "after", "advance"})
  void refundAlwaysProtectsInspectorAndReturnsDeposit(String order) throws Exception {
    configureFinance();
    UUID requestId = createRequestWithAcceptedRevisedQuote(11_000_000);
    UUID id = occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).getFirst().getId();
    assignAndSeedPublishedReport(requestId, id);
    acceptReport(requestId, id);
    String base = "/api/v1/contracts/requests/" + requestId + "/occurrences/" + id;
    var manager = principal(managerUserId, "MANAGER");
    var customer = principal(customerUserId, "CUSTOMER");
    if (order.equals("advance")) {
      makePaymentOverdue(id);
      mockMvc
          .perform(
              post(base + "/payout-advance")
                  .with(manager)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      objectMapper.writeValueAsString(
                          Map.of(
                              "amount",
                              9350000,
                              "payoutReference",
                              "ADV-" + id,
                              "reason",
                              "Platform funds",
                              "proof",
                              transferProof()))))
          .andExpect(status().isOk());
    }
    var due = occurrences.findById(id).orElseThrow().getPaymentDueAt();
    mockMvc
        .perform(
            post(base + "/confirm-payment")
                .with(manager)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("paymentReference", "CUSTOMER-" + id, "amount", 7700000))))
        .andExpect(status().isOk());
    String payout =
        objectMapper.writeValueAsString(
            Map.of("payoutReference", "INSPECTOR-" + id, "proof", transferProof()));
    if (order.equals("before"))
      mockMvc
          .perform(
              post(base + "/record-payout")
                  .with(manager)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(payout))
          .andExpect(status().isOk());
    var result =
        mockMvc
            .perform(
                post(base + "/refunds/request")
                    .with(customer)
                    .param("reason", "Mistaken acceptance"))
            .andExpect(status().isOk())
            .andReturn();
    String refundId =
        objectMapper.readTree(result.getResponse().getContentAsString()).get("data").stringValue();
    String path = base + "/refunds/" + refundId;
    mockMvc.perform(post(path + "/approve").with(manager)).andExpect(status().isOk());
    mockMvc
        .perform(
            post(path + "/complete")
                .with(manager)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "externalReference",
                            "REF-" + id,
                            "proof",
                            transferProof(),
                            "inspectorPayoutReduction",
                            1,
                            "platformCommissionAdjustment",
                            0,
                            "platformAbsorbedAmount",
                            0))))
        .andExpect(status().isOk());
    if (order.equals("after"))
      mockMvc
          .perform(
              post(base + "/record-payout")
                  .with(manager)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(payout))
          .andExpect(status().isOk());
    var o = occurrences.findById(id).orElseThrow();
    assertThat(o.getInspectorPayoutTransferDue()).isZero();
    if (order.equals("advance"))
      assertThat(o.getPayoutAdvanceRecoveredAmount()).isEqualByComparingTo("9350000");
    mockMvc
        .perform(
            post(base + "/record-payout")
                .with(manager)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("payoutReference", "SECOND-" + id, "proof", transferProof()))))
        .andExpect(status().isConflict());
    assertThat(o.getPaymentDueAt()).isEqualTo(due);
    assertThat(o.getPaymentConfirmedByUserId()).isEqualTo(managerUserId);
    assertThat(o.getCapturedSettlement()).isEqualByComparingTo("7700000");
    assertThat(o.getPaymentMethod()).isEqualTo("MANUAL_WIRE");
    assertThat(o.getRefundedAmount()).isEqualByComparingTo("11000000");
    assertThat(o.getFinalPayoutAmount()).isEqualByComparingTo("9350000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT platform_commission_adjustment FROM service_refunds WHERE occurrence_id=?",
                Integer.class,
                id))
        .isEqualTo(1650000);
    mockMvc
        .perform(
            get("/api/v1/contracts/requests/finance-history/manager")
                .param("scope", "REVENUE")
                .with(manager))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.summary.totalCustomerPaid").value(11000000))
        .andExpect(jsonPath("$.data.summary.totalRefunded").value(11000000))
        .andExpect(jsonPath("$.data.summary.totalCommissionEarned").value(0))
        .andExpect(jsonPath("$.data.summary.paidInspectorPayout").value(9350000))
        .andExpect(jsonPath("$.data.summary.pendingInspectorPayout").value(0))
        .andExpect(jsonPath("$.data.summary.cashBalance").value(-9350000));
    String timeline = "/api/v1/contracts/finance-timeline/" + id;
    var inspector = principal(inspectorUserId, "INSPECTOR");
    mockMvc
        .perform(get(timeline).with(inspector))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.proofs.length()").value(1))
        .andExpect(jsonPath("$.data.proofs[0].kind").value("PAYOUT"))
        .andExpect(jsonPath("$.data.entries[?(@.kind == 'REFUNDED')]").isEmpty())
        .andExpect(jsonPath("$.data.entries[?(@.kind == 'PAYMENT_SETTLED')]").isEmpty());
    mockMvc
        .perform(get("/api/v1/contracts/requests/finance-history/inspector/" + id).with(inspector))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.payment").doesNotExist())
        .andExpect(jsonPath("$.data.refundedAmount").doesNotExist())
        .andExpect(jsonPath("$.data.payout.recordedByUserId").doesNotExist());
    mockMvc
        .perform(get(timeline).with(principal(adminUserId, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.proofs.length()").value(2));
    mockMvc
        .perform(get(timeline).with(customer))
        .andExpect(jsonPath("$.data.entries[?(@.kind == 'PAYOUT_PAID')]").isEmpty())
        .andExpect(jsonPath("$.data.entries[?(@.kind == 'ADVANCED')]").isEmpty())
        .andExpect(jsonPath("$.data.entries[?(@.actorName != null)]").isEmpty());

    mockMvc
        .perform(get(timeline).with(customer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("REFUNDED"))
        .andExpect(jsonPath("$.data.proofs.length()").value(1));
    mockMvc
        .perform(get(timeline).with(manager))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.proofs.length()").value(2));
    mockMvc
        .perform(get(timeline).with(principal(foreignCustomerUserId, "CUSTOMER")))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(post(base + "/refunds/request").with(customer).param("reason", "Duplicate"))
        .andExpect(status().isConflict());
  }

  private void configureFinance() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/contracts/admin/finance-settings")
                .with(principal(adminUserId, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("commissionRate", 15.00))))
        .andExpect(status().isOk());
  }

  private UUID createUser(UserRole role, String email, String fullName) {
    User user = new User(email, fullName, null, UserStatus.ACTIVE);
    user.addRole(role);
    return users.saveAndFlush(user).getId();
  }

  private static RequestPostProcessor principal(UUID id, String role) {
    return jwt()
        .jwt(token -> token.subject(id.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  private void silently(ThrowingRunnable runnable) {
    try {
      runnable.run();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @FunctionalInterface
  interface ThrowingRunnable {
    void run() throws Exception;
  }
}
