package com.smartdroneinspection.inspections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.InspectionReport;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionReportRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.context.WebApplicationContext;

/**
 * The inspection collection: who may see which rows, and how paging behaves.
 *
 * <p>Role alone is never the answer. Each case pins a different scope axis — organization,
 * assignment, and the platform plane — so a regression that widens one is visible.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class InspectionListApiIntegrationTest {

  @Autowired WebApplicationContext webApplicationContext;
  @Autowired InspectionRepository inspections;
  @Autowired InspectionReportRepository reports;
  @Autowired FieldSessionRepository sessions;
  @Autowired UserRepository users;
  @Autowired JdbcTemplate jdbcTemplate;

  private InspectionTestFixture.Data fixture;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        webAppContextSetup(webApplicationContext)
            .apply(
                org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers
                    .springSecurity())
            .build();
    fixture = new InspectionTestFixture(users, inspections, jdbcTemplate).create();
  }

  @Test
  void anInspectorSeesOnlyInspectionsAssignedToThem() throws Exception {
    UUID unassigned = createInspection(fixture.reviewerId(), fixture.otherInspectorId());

    mockMvc
        .perform(get("/api/v1/inspections").with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalCount").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(fixture.inspectionId().toString()));

    // The same organization holds an inspection this Inspector was not assigned to; role alone
    // must not expose it.
    assertThat(unassigned).isNotEqualTo(fixture.inspectionId());
  }

  @Test
  void anOrganizationAdminSeesEveryInspectionInTheirOrganizationOnly() throws Exception {
    createInspection(fixture.outsiderId(), fixture.otherInspectorId());

    mockMvc
        .perform(get("/api/v1/inspections").with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalCount").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(fixture.inspectionId().toString()));
  }

  @Test
  void anOrganizationAdminFromAnotherOrganizationSeesNothing() throws Exception {
    mockMvc
        .perform(get("/api/v1/inspections").with(principal(fixture.outsiderId(), "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalCount").value(0))
        .andExpect(jsonPath("$.data.items").isEmpty());
  }

  @Test
  void aPlatformAdminReadsAcrossOrganizations() throws Exception {
    UUID adminId = createPlatformAdmin();
    UUID foreignInspection = createInspection(fixture.outsiderId(), null);

    // The suite shares one container, so an absolute total would count other tests' fixtures.
    // What matters is that ADMIN sees both tenants, which an organization-scoped caller cannot.
    mockMvc
        .perform(
            get("/api/v1/inspections").param("pageSize", "100").with(principal(adminId, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.items[?(@.id == '%s')]".formatted(fixture.inspectionId())).exists())
        .andExpect(jsonPath("$.data.items[?(@.id == '%s')]".formatted(foreignInspection)).exists());

    mockMvc
        .perform(get("/api/v1/inspections").with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.items[?(@.id == '%s')]".formatted(fixture.inspectionId())).exists())
        .andExpect(
            jsonPath("$.data.items[?(@.id == '%s')]".formatted(foreignInspection)).doesNotExist());
  }

  @Test
  void pagingIsBoundedAndReportsTheRequestedWindow() throws Exception {
    for (int index = 0; index < 4; index++) {
      createInspection(fixture.reviewerId(), fixture.inspectorId());
    }

    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("page", "1")
                .param("pageSize", "2")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(1))
        .andExpect(jsonPath("$.data.pageSize").value(2))
        .andExpect(jsonPath("$.data.totalCount").value(5))
        .andExpect(jsonPath("$.data.totalPages").value(3))
        .andExpect(jsonPath("$.data.items.length()").value(2));

    // The last page holds the remainder, so the five rows are accounted for across pages.
    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("page", "3")
                .param("pageSize", "2")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1));
  }

  @Test
  void anOutOfRangePageSizeIsClampedRatherThanRejected() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("pageSize", "5000")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.pageSize").value(100));
  }

  @Test
  void theReportListReturnsOnlyInspectionsThatCarryAReport() throws Exception {
    UUID withoutReport = createInspection(fixture.reviewerId(), fixture.inspectorId());
    createReport(fixture.inspectionId(), fixture.inspectorId());

    mockMvc
        .perform(
            get("/api/v1/inspections/with-reports")
                .with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalCount").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(fixture.inspectionId().toString()));

    assertThat(withoutReport).isNotEqualTo(fixture.inspectionId());
  }

  @Test
  void aListRowCarriesItsLatestReportStatusAndVersion() throws Exception {
    createReport(fixture.inspectionId(), fixture.inspectorId());

    mockMvc
        .perform(get("/api/v1/inspections").with(principal(fixture.reviewerId(), "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].reportStatus").value("SUBMITTED"))
        .andExpect(jsonPath("$.data.items[0].reportVersionNo").value(1))
        .andExpect(jsonPath("$.data.items[0].reportId").isNotEmpty());
  }

  @Test
  void anInspectorOnlySeesReportsForTheirOwnInspections() throws Exception {
    UUID otherInspection = createInspection(fixture.reviewerId(), fixture.otherInspectorId());
    createReport(otherInspection, fixture.otherInspectorId());
    createReport(fixture.inspectionId(), fixture.inspectorId());

    mockMvc
        .perform(
            get("/api/v1/inspections/with-reports")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalCount").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(fixture.inspectionId().toString()));
  }

  @Test
  void anOrganizationAdminFromAnotherOrganizationSeesNoReports() throws Exception {
    createReport(fixture.inspectionId(), fixture.inspectorId());

    mockMvc
        .perform(
            get("/api/v1/inspections/with-reports")
                .with(principal(fixture.outsiderId(), "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalCount").value(0))
        .andExpect(jsonPath("$.data.items").isEmpty());
  }

  @Test
  void statusFilterIsolatesOverdueReassignmentPendingAndAbortedAcrossPages() throws Exception {
    UUID managerId = createPlatformManager();
    Instant now = Instant.now();

    Inspection overdueRow =
        new Inspection(
            fixture.reviewerId(),
            fixture.assetId(),
            fixture.inspectorId(),
            null,
            now.minus(4, ChronoUnit.HOURS),
            now.minus(2, ChronoUnit.HOURS));
    overdueRow.markOverdueNotified(now.minus(90, ChronoUnit.MINUTES));
    UUID overdueId = inspections.saveAndFlush(overdueRow).getId();

    Inspection declinedRow =
        new Inspection(
            fixture.reviewerId(),
            fixture.assetId(),
            fixture.inspectorId(),
            null,
            now.plus(1, ChronoUnit.DAYS),
            now.plus(1, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS));
    declinedRow.decline(fixture.inspectorId(), "Unavailable");
    UUID declinedId = inspections.saveAndFlush(declinedRow).getId();

    Inspection pendingRow =
        new Inspection(
            fixture.reviewerId(),
            fixture.assetId(),
            fixture.inspectorId(),
            null,
            now.plus(2, ChronoUnit.DAYS),
            now.plus(2, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS));
    pendingRow.markPendingAcceptance();
    UUID pendingId = inspections.saveAndFlush(pendingRow).getId();

    Inspection abortedRow =
        new Inspection(
            fixture.reviewerId(),
            fixture.assetId(),
            fixture.inspectorId(),
            null,
            now.minus(3, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));
    UUID abortedId = inspections.saveAndFlush(abortedRow).getId();
    FieldSession abortedSession =
        new FieldSession(abortedId, FieldSession.IN_PROGRESS, now.minus(3, ChronoUnit.HOURS));
    abortedSession.abort("High wind", fixture.inspectorId());
    sessions.saveAndFlush(abortedSession);

    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("status", "OVERDUE")
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.items[?(@.id == '%s')].overdue".formatted(overdueId)).value(true))
        .andExpect(jsonPath("$.data.items[?(@.id == '%s')]".formatted(declinedId)).doesNotExist())
        .andExpect(jsonPath("$.data.items[?(@.id == '%s')]".formatted(abortedId)).doesNotExist());

    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("status", "REASSIGNMENT_REQUIRED")
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.items[?(@.id == '%s')].reassignmentRequired".formatted(declinedId))
                .value(true))
        .andExpect(jsonPath("$.data.items[?(@.id == '%s')]".formatted(overdueId)).doesNotExist());

    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("status", "PENDING_ACCEPTANCE")
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.items[?(@.id == '%s')].assignmentStatus".formatted(pendingId))
                .value("PENDING_ACCEPTANCE"))
        .andExpect(jsonPath("$.data.items[?(@.id == '%s')]".formatted(declinedId)).doesNotExist());

    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("status", "SESSION_ABORTED")
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.items[?(@.id == '%s')].latestSessionStatus".formatted(abortedId))
                .value("ABORTED"))
        .andExpect(jsonPath("$.data.items[?(@.id == '%s')]".formatted(overdueId)).doesNotExist());

    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("status", "NOT_A_STATUS")
                .with(principal(managerId, "MANAGER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_STATUS_FILTER"));
  }

  @Test
  void defaultPrioritySortOrdersAllSixTiersAndSupportsServerSideScheduleAndAmountSorts()
      throws Exception {
    UUID isolatedCustomer = createIsolatedCustomer();
    UUID isolatedAsset = createAssetIn(isolatedCustomer);
    UUID isolatedInspector = createInspectorIn(isolatedCustomer);
    UUID droneId = createDrone(isolatedInspector);
    Instant now = Instant.now();

    // Tier 1: OVERDUE, REASSIGNMENT_REQUIRED (DECLINED), SESSION_ABORTED (incl. FIELD_COMPLETED)
    Inspection overdueLate =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.SCHEDULED,
            now.minus(5, ChronoUnit.HOURS),
            now.minus(3, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));
    overdueLate.markOverdueNotified(now.minus(2, ChronoUnit.HOURS));
    overdueLate = inspections.saveAndFlush(overdueLate);

    Inspection declinedEarly =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.SCHEDULED,
            now.minus(10, ChronoUnit.HOURS),
            now.minus(8, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));
    declinedEarly.decline(isolatedInspector, "Unavailable");
    declinedEarly = inspections.saveAndFlush(declinedEarly);
    updateTimestamps(declinedEarly.getId(), now.minus(1, ChronoUnit.HOURS));

    Inspection fieldAborted =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.FIELD_COMPLETED,
            now.minus(7, ChronoUnit.HOURS),
            now.minus(6, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));
    FieldSession abortedFs =
        new FieldSession(
            fieldAborted.getId(), FieldSession.IN_PROGRESS, now.minus(7, ChronoUnit.HOURS));
    abortedFs.abort("Storm", isolatedInspector);
    sessions.saveAndFlush(abortedFs);

    // Tier 2: IN_PROGRESS -> plannedStartAt ASC
    Inspection inProgressLate =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.IN_PROGRESS,
            now.plus(3, ChronoUnit.HOURS),
            now.plus(5, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));
    Inspection inProgressEarly =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.IN_PROGRESS,
            now.plus(1, ChronoUnit.HOURS),
            now.plus(2, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));

    // Tier 3: SCHEDULED (incl. PENDING_ACCEPTANCE) -> plannedStartAt ASC, NULL last
    Inspection scheduledPending =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.SCHEDULED,
            now.plus(1, ChronoUnit.DAYS),
            now.plus(1, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));
    scheduledPending.markPendingAcceptance();
    scheduledPending = inspections.saveAndFlush(scheduledPending);

    Inspection scheduledLater =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.SCHEDULED,
            now.plus(4, ChronoUnit.DAYS),
            now.plus(4, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS));

    // Tier 4: FIELD_COMPLETED & UNDER_REVIEW -> updatedAt DESC
    Inspection fieldCompletedOlder =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.FIELD_COMPLETED,
            now.minus(2, ChronoUnit.DAYS),
            now.minus(2, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now.minus(3, ChronoUnit.HOURS));
    Inspection underReviewNewer =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.UNDER_REVIEW,
            now.minus(5, ChronoUnit.DAYS),
            now.minus(5, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now.minus(5, ChronoUnit.MINUTES));

    // Tier 5: COMPLETED -> plannedStartAt DESC
    Inspection completedOlder =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.COMPLETED,
            now.minus(10, ChronoUnit.DAYS),
            now.minus(10, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.MINUTES));
    Inspection completedNewer =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.COMPLETED,
            now.minus(3, ChronoUnit.DAYS),
            now.minus(3, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now.minus(10, ChronoUnit.DAYS));

    // Tier 6: CANCELLED -> updatedAt DESC
    Inspection cancelledRow =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.CANCELLED,
            now.plus(10, ChronoUnit.DAYS),
            now.plus(10, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now);

    // Attach invoice prices to verify AMOUNT_DESC across pages (NULL prices last)
    // completedOlder has a PUBLISHED unaccepted report + PENDING payment -> CUSTOMER action due
    InspectionReport publishedUnaccepted = createReport(completedOlder.getId(), isolatedInspector);
    jdbcTemplate.update(
        "UPDATE inspection_reports SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP WHERE id = ?",
        publishedUnaccepted.getId());
    attachCommercialState(
        isolatedCustomer,
        isolatedAsset,
        isolatedInspector,
        droneId,
        completedOlder.getId(),
        9_000_000,
        "PENDING",
        "PENDING",
        false);
    attachCommercialState(
        isolatedCustomer,
        isolatedAsset,
        isolatedInspector,
        droneId,
        scheduledLater.getId(),
        15_000_000,
        "PENDING",
        "PENDING",
        false);
    attachCommercialState(
        isolatedCustomer,
        isolatedAsset,
        isolatedInspector,
        droneId,
        cancelledRow.getId(),
        12_000_000,
        "PENDING",
        "PENDING",
        false);

    // completedNewer is fully accepted & PAID + payout PAID -> Settled
    InspectionReport publishedSettled = createReport(completedNewer.getId(), isolatedInspector);
    jdbcTemplate.update(
        "UPDATE inspection_reports SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP WHERE id = ?",
        publishedSettled.getId());
    attachCommercialState(
        isolatedCustomer,
        isolatedAsset,
        isolatedInspector,
        droneId,
        completedNewer.getId(),
        7_000_000,
        "PAID",
        "PAID",
        true);

    // Default (omitted sort) == CREATED_DESC (created_at DESC, id DESC)
    jdbcTemplate.update(
        "UPDATE inspections SET created_at = ? WHERE id = ?",
        java.sql.Timestamp.from(now.plus(1, ChronoUnit.HOURS)),
        cancelledRow.getId());
    jdbcTemplate.update(
        "UPDATE inspections SET created_at = ? WHERE id = ?",
        java.sql.Timestamp.from(now.plus(2, ChronoUnit.HOURS)),
        scheduledLater.getId());
    var defaultCreatedResult =
        mockMvc
            .perform(
                get("/api/v1/inspections")
                    .param("pageSize", "2")
                    .with(principal(isolatedCustomer, "CUSTOMER")))
            .andExpect(status().isOk())
            .andReturn();
    java.util.List<String> createdIds =
        com.jayway.jsonpath.JsonPath.read(
            defaultCreatedResult.getResponse().getContentAsString(), "$.data.items[*].id");
    assertThat(createdIds)
        .containsExactly(scheduledLater.getId().toString(), cancelledRow.getId().toString());

    // CUSTOMER Option B PRIORITY order:
    // 1. Report ready / Payment due -> 2. Urgent -> 3. IN_PROGRESS -> 4. UNDER_REVIEW
    // 5. FIELD_COMPLETED -> 6. SCHEDULED -> 7. Settled -> 8. CANCELLED
    var defaultResult =
        mockMvc
            .perform(
                get("/api/v1/inspections")
                    .param("sort", "PRIORITY")
                    .param("pageSize", "20")
                    .with(principal(isolatedCustomer, "CUSTOMER")))
            .andExpect(status().isOk())
            .andReturn();
    java.util.List<String> priorityIds =
        com.jayway.jsonpath.JsonPath.read(
            defaultResult.getResponse().getContentAsString(), "$.data.items[*].id");
    assertThat(priorityIds)
        .containsExactly(
            completedOlder.getId().toString(),
            declinedEarly.getId().toString(),
            fieldAborted.getId().toString(),
            overdueLate.getId().toString(),
            inProgressEarly.getId().toString(),
            inProgressLate.getId().toString(),
            underReviewNewer.getId().toString(),
            fieldCompletedOlder.getId().toString(),
            scheduledPending.getId().toString(),
            scheduledLater.getId().toString(),
            completedNewer.getId().toString(),
            cancelledRow.getId().toString());

    // CUSTOMER NEEDS_ACTION isolates only the unaccepted published report
    var customerNeedsAction =
        mockMvc
            .perform(
                get("/api/v1/inspections")
                    .param("status", "NEEDS_ACTION")
                    .with(principal(isolatedCustomer, "CUSTOMER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalCount").value(1))
            .andReturn();
    java.util.List<String> customerActionIds =
        com.jayway.jsonpath.JsonPath.read(
            customerNeedsAction.getResponse().getContentAsString(), "$.data.items[*].id");
    assertThat(customerActionIds).containsExactly(completedOlder.getId().toString());

    // INSPECTOR Option B PRIORITY order:
    // 1. Urgent / PENDING_ACCEPTANCE -> 2. IN_PROGRESS -> 3. RETURNED -> 4. FIELD_COMPLETED
    // 5. SCHEDULED -> 6. UNDER_REVIEW -> 7. Unsettled published -> 8. DECLINED -> 9. Settled -> 10.
    // CANCELLED
    InspectionReport returnedReport = createReport(fieldCompletedOlder.getId(), isolatedInspector);
    jdbcTemplate.update(
        "UPDATE inspection_reports SET status = 'RETURNED', return_reason = 'Clarify image' WHERE id = ?",
        returnedReport.getId());
    var inspectorResult =
        mockMvc
            .perform(
                get("/api/v1/inspections")
                    .param("sort", "PRIORITY")
                    .param("pageSize", "20")
                    .with(principal(isolatedInspector, "INSPECTOR")))
            .andExpect(status().isOk())
            .andReturn();
    java.util.List<String> inspectorIds =
        com.jayway.jsonpath.JsonPath.read(
            inspectorResult.getResponse().getContentAsString(), "$.data.items[*].id");
    assertThat(inspectorIds)
        .containsExactly(
            fieldAborted.getId().toString(),
            overdueLate.getId().toString(),
            scheduledPending.getId().toString(),
            inProgressEarly.getId().toString(),
            inProgressLate.getId().toString(),
            fieldCompletedOlder.getId().toString(),
            scheduledLater.getId().toString(),
            underReviewNewer.getId().toString(),
            completedOlder.getId().toString(),
            declinedEarly.getId().toString(),
            completedNewer.getId().toString(),
            cancelledRow.getId().toString());

    // INSPECTOR NEEDS_ACTION returns urgent/pending + returned (excludes IN_PROGRESS, SCHEDULED,
    // UNDER_REVIEW, DECLINED)
    var inspectorNeedsAction =
        mockMvc
            .perform(
                get("/api/v1/inspections")
                    .param("status", "NEEDS_ACTION")
                    .param("sort", "PRIORITY")
                    .with(principal(isolatedInspector, "INSPECTOR")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalCount").value(4))
            .andReturn();
    java.util.List<String> inspectorActionIds =
        com.jayway.jsonpath.JsonPath.read(
            inspectorNeedsAction.getResponse().getContentAsString(), "$.data.items[*].id");
    assertThat(inspectorActionIds)
        .containsExactly(
            fieldAborted.getId().toString(),
            overdueLate.getId().toString(),
            scheduledPending.getId().toString(),
            fieldCompletedOlder.getId().toString());

    // SCHEDULE_DESC across page boundary
    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("sort", "SCHEDULE_DESC")
                .param("page", "1")
                .param("pageSize", "2")
                .with(principal(isolatedCustomer, "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].id").value(cancelledRow.getId().toString()))
        .andExpect(jsonPath("$.data.items[1].id").value(scheduledLater.getId().toString()));

    // AMOUNT_DESC across page boundary
    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("sort", "AMOUNT_DESC")
                .param("page", "1")
                .param("pageSize", "2")
                .with(principal(isolatedCustomer, "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].id").value(scheduledLater.getId().toString()))
        .andExpect(jsonPath("$.data.items[1].id").value(cancelledRow.getId().toString()));
    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("sort", "AMOUNT_DESC")
                .param("page", "2")
                .param("pageSize", "2")
                .with(principal(isolatedCustomer, "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].id").value(completedOlder.getId().toString()));

    // with-reports endpoint honors sort parameter
    mockMvc
        .perform(
            get("/api/v1/inspections/with-reports")
                .param("sort", "SCHEDULE_ASC")
                .with(principal(isolatedCustomer, "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].id").value(completedOlder.getId().toString()))
        .andExpect(jsonPath("$.data.items[1].id").value(completedNewer.getId().toString()));

    // Invalid sort parameter returns 400 INVALID_SORT_ORDER
    mockMvc
        .perform(
            get("/api/v1/inspections")
                .param("sort", "INVALID_SORT")
                .with(principal(isolatedCustomer, "CUSTOMER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_SORT_ORDER"));

    // MANAGER Option B PRIORITY order + NEEDS_ACTION (isolated via payoutEligible fixture)
    UUID managerId = createPlatformManager();
    Inspection payoutEligible =
        saveInspectionWithTimes(
            isolatedCustomer,
            isolatedAsset,
            isolatedInspector,
            InspectionStatus.COMPLETED,
            now.minus(8, ChronoUnit.DAYS),
            now.minus(8, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS),
            now.minus(2, ChronoUnit.MINUTES));
    InspectionReport payoutReport = createReport(payoutEligible.getId(), isolatedInspector);
    jdbcTemplate.update(
        "UPDATE inspection_reports SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP WHERE id = ?",
        payoutReport.getId());
    attachCommercialState(
        isolatedCustomer,
        isolatedAsset,
        isolatedInspector,
        droneId,
        payoutEligible.getId(),
        11_000_000,
        "PAID",
        "ELIGIBLE",
        true);

    var managerResult =
        mockMvc
            .perform(
                get("/api/v1/inspections")
                    .param("sort", "PRIORITY")
                    .param("pageSize", "100")
                    .with(principal(managerId, "MANAGER")))
            .andExpect(status().isOk())
            .andReturn();
    java.util.List<String> managerIds =
        com.jayway.jsonpath.JsonPath.read(
            managerResult.getResponse().getContentAsString(), "$.data.items[*].id");
    assertThat(managerIds.indexOf(declinedEarly.getId().toString()))
        .isLessThan(managerIds.indexOf(underReviewNewer.getId().toString()));
    assertThat(managerIds.indexOf(underReviewNewer.getId().toString()))
        .isLessThan(managerIds.indexOf(inProgressEarly.getId().toString()));
    assertThat(managerIds.indexOf(inProgressLate.getId().toString()))
        .isLessThan(managerIds.indexOf(payoutEligible.getId().toString()));
    assertThat(managerIds.indexOf(payoutEligible.getId().toString()))
        .isLessThan(managerIds.indexOf(scheduledPending.getId().toString()));
    assertThat(managerIds.indexOf(scheduledLater.getId().toString()))
        .isLessThan(managerIds.indexOf(completedOlder.getId().toString()));
    assertThat(managerIds.indexOf(completedOlder.getId().toString()))
        .isLessThan(managerIds.indexOf(fieldCompletedOlder.getId().toString()));
    assertThat(managerIds.indexOf(fieldCompletedOlder.getId().toString()))
        .isLessThan(managerIds.indexOf(completedNewer.getId().toString()));
    assertThat(managerIds.indexOf(completedNewer.getId().toString()))
        .isLessThan(managerIds.indexOf(cancelledRow.getId().toString()));

    var managerNeedsAction =
        mockMvc
            .perform(
                get("/api/v1/inspections")
                    .param("status", "NEEDS_ACTION")
                    .param("pageSize", "100")
                    .with(principal(managerId, "MANAGER")))
            .andExpect(status().isOk())
            .andReturn();
    java.util.List<String> managerActionIds =
        com.jayway.jsonpath.JsonPath.read(
            managerNeedsAction.getResponse().getContentAsString(), "$.data.items[*].id");
    assertThat(managerActionIds)
        .contains(
            declinedEarly.getId().toString(),
            fieldAborted.getId().toString(),
            overdueLate.getId().toString(),
            underReviewNewer.getId().toString(),
            payoutEligible.getId().toString())
        .doesNotContain(
            inProgressEarly.getId().toString(),
            scheduledLater.getId().toString(),
            completedOlder.getId().toString(),
            fieldCompletedOlder.getId().toString(),
            completedNewer.getId().toString(),
            cancelledRow.getId().toString());
  }

  private UUID createIsolatedCustomer() {
    User customer =
        new User(
            "sort-customer-" + UUID.randomUUID() + "@example.test",
            "Sort customer",
            null,
            UserStatus.ACTIVE);
    customer.addRole(UserRole.CUSTOMER);
    return users.saveAndFlush(customer).getId();
  }

  private UUID createDrone(UUID inspectorId) {
    UUID droneId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO drones (id, serial_number, model, serviceability, inspector_owner_id,
                            created_at, updated_at, row_version)
        VALUES (?, ?, 'DJI M30T', 'ACTIVE', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
        """,
        droneId,
        "SN-" + UUID.randomUUID(),
        inspectorId);
    return droneId;
  }

  private Inspection saveInspectionWithTimes(
      UUID ownerCustomerId,
      UUID assetId,
      UUID inspectorId,
      InspectionStatus status,
      Instant plannedStartAt,
      Instant plannedEndAt,
      Instant updatedAt) {
    Inspection inspection =
        new Inspection(ownerCustomerId, assetId, inspectorId, null, plannedStartAt, plannedEndAt);
    if (status != InspectionStatus.SCHEDULED) {
      inspection.moveTo(status);
    }
    Inspection saved = inspections.saveAndFlush(inspection);
    updateTimestamps(saved.getId(), updatedAt);
    return saved;
  }

  private void updateTimestamps(UUID inspectionId, Instant updatedAt) {
    jdbcTemplate.update(
        "UPDATE inspections SET updated_at = ? WHERE id = ?",
        java.sql.Timestamp.from(updatedAt),
        inspectionId);
  }

  private void attachCommercialState(
      UUID customerId,
      UUID assetId,
      UUID inspectorId,
      UUID droneId,
      UUID inspectionId,
      long totalPrice,
      String paymentStatus,
      String payoutStatus,
      boolean reportAccepted) {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO service_requests (
          id, owner_customer_id, asset_id, description,
          requested_from, requested_until, timezone, request_type, status,
          created_at, updated_at, row_version
        )
        VALUES (?, ?, ?, 'Sort test request', CURRENT_DATE, CURRENT_DATE + 1,
                'Asia/Ho_Chi_Minh', 'ONE_TIME', 'OPEN', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
        """,
        requestId,
        customerId,
        assetId);
    jdbcTemplate.update(
        """
        INSERT INTO service_request_occurrences (
          id, request_id, occurrence_index, planned_start_at, planned_end_at,
          status, inspector_id, drone_id, inspection_id, created_at, updated_at, row_version
        )
        VALUES (?, ?, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '2 hours',
                'ASSIGNED', ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
        """,
        occurrenceId,
        requestId,
        inspectorId,
        droneId,
        inspectionId);
    jdbcTemplate.update(
        """
        INSERT INTO service_invoices (
          occurrence_id, total_price, report_accepted_at, created_at, updated_at, row_version
        )
        VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
        """,
        occurrenceId,
        totalPrice,
        reportAccepted ? java.sql.Timestamp.from(Instant.now()) : null);
    jdbcTemplate.update(
        """
        INSERT INTO service_payments (
          occurrence_id, payment_status, refunded_amount, refund_status,
          created_at, updated_at, row_version
        )
        VALUES (?, ?, 0, 'NONE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
        """,
        occurrenceId,
        paymentStatus);
    jdbcTemplate.update(
        """
        INSERT INTO inspector_payouts (
          occurrence_id, inspector_id, payout_status, payout_held_for_refund,
          created_at, updated_at, row_version
        )
        VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
        """,
        occurrenceId,
        inspectorId,
        payoutStatus);
  }

  /**
   * The schema carries composite asset and inspector foreign keys, so an inspection can only be
   * created when both belong to its own organization. That constraint is itself part of why a
   * cross-tenant row cannot be forged by passing another organization's asset or inspector.
   *
   * @param inspectorId an inspector of {@code organizationId}, or null to create one there
   */
  private UUID createInspection(UUID ownerCustomerId, UUID inspectorId) {
    UUID assetId =
        fixture.reviewerId().equals(ownerCustomerId)
            ? fixture.assetId()
            : createAssetIn(ownerCustomerId);
    UUID resolvedInspector =
        fixture.reviewerId().equals(ownerCustomerId) && inspectorId != null
            ? inspectorId
            : createInspectorIn(ownerCustomerId);
    return inspections
        .saveAndFlush(
            new com.smartdroneinspection.inspections.domain.Inspection(
                ownerCustomerId, assetId, resolvedInspector, null, null, null))
        .getId();
  }

  private UUID createInspectorIn(UUID ownerCustomerId) {
    User inspector =
        new User(
            "list-inspector-" + UUID.randomUUID() + "@example.test",
            "List inspector",
            null,
            UserStatus.ACTIVE);
    inspector.addRole(UserRole.INSPECTOR);
    return users.saveAndFlush(inspector).getId();
  }

  private UUID createAssetIn(UUID ownerCustomerId) {
    UUID categoryId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO asset_categories (id, code, name, description, active)
        VALUES (?, ?, 'Bridge', 'Inspection list fixture category', TRUE)
        """,
        categoryId,
        ("CAT" + UUID.randomUUID()).toUpperCase(java.util.Locale.ROOT));
    UUID assetId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO assets (id, owner_customer_id, category_id, asset_code, name, location_label, status,
                            created_at, updated_at, row_version)
        VALUES (?, ?, ?, ?, 'Main span', 'District 1', 'ACTIVE',
                CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
        """,
        assetId,
        ownerCustomerId,
        categoryId,
        ("AST" + UUID.randomUUID()).toUpperCase(java.util.Locale.ROOT));
    return assetId;
  }

  private InspectionReport createReport(UUID inspectionId, UUID authorId) {
    return reports.saveAndFlush(new InspectionReport(inspectionId, 1, "{}"));
  }

  private UUID createPlatformAdmin() {
    User admin =
        new User(
            "list-admin-" + UUID.randomUUID() + "@example.test",
            "List platform admin",
            null,
            UserStatus.ACTIVE);
    admin.addRole(UserRole.ADMIN);
    return users.saveAndFlush(admin).getId();
  }

  private UUID createPlatformManager() {
    User manager =
        new User(
            "list-manager-" + UUID.randomUUID() + "@example.test",
            "List platform manager",
            null,
            UserStatus.ACTIVE);
    manager.addRole(UserRole.MANAGER);
    return users.saveAndFlush(manager).getId();
  }

  private static RequestPostProcessor principal(UUID userId, String role) {
    return jwt()
        .jwt(
            jwt -> jwt.subject(userId.toString()).claim("roles", java.util.List.of("ROLE_" + role)))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }
}
