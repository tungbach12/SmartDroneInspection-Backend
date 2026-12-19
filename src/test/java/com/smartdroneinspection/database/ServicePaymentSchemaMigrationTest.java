package com.smartdroneinspection.database;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetCategory;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.repository.AssetCategoryRepository;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ServicePaymentSchemaMigrationTest {

  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired UserRepository users;
  @Autowired AssetCategoryRepository categories;
  @Autowired AssetRepository assets;
  @Autowired DroneRepository drones;
  @Autowired ServiceRequestRepository requests;
  @Autowired ServiceRequestOccurrenceRepository occurrences;
  @Autowired InspectionRepository inspections;

  @Test
  void createsDedicatedPaymentTablesAndRemovesFinanceColumnsFromOccurrence() {
    jdbcTemplate.queryForObject(
        "SELECT version FROM flyway_schema_history WHERE version = '1'", String.class);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = current_schema() AND table_name IN ('service_invoices', 'service_payments', 'inspector_payouts')",
                Integer.class))
        .isEqualTo(3);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'service_request_occurrences' AND column_name IN ('total_price', 'payment_status', 'payos_order_code', 'gateway_order_code', 'payout_status')",
                Integer.class))
        .isZero();
    assertColumns(
        "service_invoices",
        "occurrence_id",
        "total_price",
        "commission_rate",
        "report_accepted_at");
    assertColumns(
        "service_payments",
        "occurrence_id",
        "payment_status",
        "gateway_order_code",
        "payment_method",
        "payment_due_at",
        "payment_overdue_notified_at",
        "refunded_amount",
        "refund_status");
    assertColumns(
        "inspector_payouts",
        "occurrence_id",
        "payout_status",
        "payout_reference",
        "payout_recorded_at",
        "payout_held_for_refund",
        "payout_recorded_by_user_id",
        "final_payout_amount");
    assertColumns(
        "service_refunds",
        "id",
        "occurrence_id",
        "amount",
        "inspector_payout_reduction",
        "platform_commission_adjustment",
        "platform_absorbed_amount",
        "refund_reference",
        "reason",
        "request_reference",
        "inspector_receivable_amount",
        "platform_absorbed_plan_amount",
        "refund_status",
        "initiated_by_user_id",
        "initiated_at",
        "completed_by_user_id",
        "completed_at",
        "cancelled_by_user_id",
        "cancelled_at",
        "cancellation_reason");
    assertColumns(
        "inspector_receivables",
        "id",
        "refund_id",
        "occurrence_id",
        "inspector_id",
        "assessed_amount",
        "source_reference",
        "reason",
        "recorded_by_user_id",
        "recorded_at",
        "row_version");
    assertColumns(
        "inspector_receivable_recoveries",
        "id",
        "receivable_id",
        "amount",
        "external_reference",
        "note",
        "recorded_by_user_id",
        "recorded_at");
  }

  @Test
  void persistsInvoicePaymentAndPayoutAlongsideScheduledOccurrence() {
    User customer =
        users.saveAndFlush(
            new User(
                "payment-test-" + UUID.randomUUID() + "@example.test",
                "Payment Test Customer",
                "test-password-hash",
                UserStatus.ACTIVE));
    User inspector =
        users.saveAndFlush(
            new User(
                "payment-inspector-" + UUID.randomUUID() + "@example.test",
                "Payment Test Inspector",
                "test-password-hash",
                UserStatus.ACTIVE));
    AssetCategory category =
        categories.saveAndFlush(
            new AssetCategory(
                "PAY-" + UUID.randomUUID().toString().substring(0, 8), "Payment Test", null, true));
    Asset asset =
        assets.saveAndFlush(
            new Asset(
                customer.getId(),
                category.getId(),
                "PAY-" + UUID.randomUUID().toString().substring(0, 8),
                "Payment Test Asset",
                null,
                "{}",
                null,
                null,
                null,
                java.util.List.of("Structure"),
                customer.getId()));
    ServiceRequest request =
        requests.saveAndFlush(
            new ServiceRequest(
                customer.getId(),
                asset.getId(),
                customer.getId(),
                "Payment Test Request",
                LocalDate.now(),
                LocalDate.now(),
                "UTC",
                LocalTime.of(8, 0),
                LocalTime.of(17, 0),
                ServiceRequest.RequestType.ONE_TIME,
                null,
                null,
                null,
                null));
    Drone drone =
        drones.saveAndFlush(
            Drone.createInspectorOwned(
                inspector.getId(),
                "PAY-DRONE-" + UUID.randomUUID().toString().substring(0, 8),
                "Test Drone",
                "Test Manufacturer",
                "PAY-REG-" + UUID.randomUUID().toString().substring(0, 8),
                "payment-test/registration.pdf",
                Instant.now().plusSeconds(365L * 24 * 60 * 60)));
    Instant start = Instant.now().plusSeconds(3600);
    Inspection inspection =
        inspections.saveAndFlush(
            new Inspection(
                customer.getId(),
                asset.getId(),
                inspector.getId(),
                drone.getId(),
                start,
                start.plusSeconds(3600)));
    inspection.markPartnerAssignment();
    inspections.saveAndFlush(inspection);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(request.getId(), 1, start, start.plusSeconds(3600));
    occurrence.assign(inspector.getId(), drone.getId(), inspection.getId(), customer.getId());
    occurrence.snapshotFinance(new BigDecimal("11000000.00"), new BigDecimal("15.00"));
    occurrence.acceptReport();
    occurrence.assignSepayOrder(9922334455L);
    occurrence.confirmOnlinePayment("PAY-TEST-REF", new BigDecimal("11000000.00"), "SEPAY");
    occurrence.recordPayout("BANK-TRANSFER-REF", customer.getId());
    occurrences.saveAndFlush(occurrence);

    UUID occurrenceId = occurrence.getId();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT total_price FROM service_invoices WHERE occurrence_id = ?",
                BigDecimal.class,
                occurrenceId))
        .isEqualByComparingTo("11000000.00");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT payment_status FROM service_payments WHERE occurrence_id = ?",
                String.class,
                occurrenceId))
        .isEqualTo("PAID");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT gateway_order_code FROM service_payments WHERE occurrence_id = ?",
                Long.class,
                occurrenceId))
        .isEqualTo(9922334455L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT inspector_id FROM inspector_payouts WHERE occurrence_id = ?",
                UUID.class,
                occurrenceId))
        .isEqualTo(inspector.getId());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT payout_reference FROM inspector_payouts WHERE occurrence_id = ?",
                String.class,
                occurrenceId))
        .isEqualTo("BANK-TRANSFER-REF");
  }

  @Test
  @Transactional
  void v117BackfillsMissingInspectorPayoutsIdempotently() throws IOException {
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT success FROM flyway_schema_history WHERE version = '117'", Boolean.class))
        .isTrue();

    String suffix = UUID.randomUUID().toString().substring(0, 8);
    User customer =
        users.saveAndFlush(
            new User(
                "payout-backfill-cust-" + suffix + "@test.com",
                "Customer Backfill",
                "test-password-hash",
                UserStatus.ACTIVE));
    User inspector =
        users.saveAndFlush(
            new User(
                "payout-backfill-insp-" + suffix + "@test.com",
                "Inspector Backfill",
                "test-password-hash",
                UserStatus.ACTIVE));
    AssetCategory category =
        categories.saveAndFlush(
            new AssetCategory("BACKFILL-" + suffix, "Backfill Category", null, true));
    Asset asset =
        assets.saveAndFlush(
            new Asset(
                customer.getId(),
                category.getId(),
                "BACKFILL-" + suffix,
                "Backfill Asset",
                null,
                "{}",
                null,
                null,
                null,
                java.util.List.of("Structure"),
                customer.getId()));
    ServiceRequest request =
        requests.saveAndFlush(
            new ServiceRequest(
                customer.getId(),
                asset.getId(),
                customer.getId(),
                "Backfill Request",
                LocalDate.now(),
                LocalDate.now(),
                "UTC",
                LocalTime.of(8, 0),
                LocalTime.of(17, 0),
                ServiceRequest.RequestType.ONE_TIME,
                null,
                null,
                null,
                null));

    Drone drone =
        drones.saveAndFlush(
            Drone.createInspectorOwned(
                inspector.getId(),
                "BACKFILL-DRONE-" + suffix,
                "Backfill Drone",
                "Test Manufacturer",
                "BACKFILL-REG-" + suffix,
                "backfill-test/registration.pdf",
                Instant.now().plusSeconds(365L * 24 * 60 * 60)));

    Instant now = Instant.now();
    UUID unpaidAssigned =
        insertOccurrenceForBackfill(
            request.getId(),
            customer.getId(),
            asset.getId(),
            drone.getId(),
            1,
            inspector.getId(),
            "PAYMENT_DUE",
            now);
    UUID pendingUnassigned =
        insertOccurrenceForBackfill(
            request.getId(),
            customer.getId(),
            asset.getId(),
            drone.getId(),
            2,
            null,
            "PENDING",
            now);
    UUID paidNoRefund =
        insertOccurrenceForBackfill(
            request.getId(),
            customer.getId(),
            asset.getId(),
            drone.getId(),
            3,
            inspector.getId(),
            "PAID",
            now);
    UUID paidInitiatedRefund =
        insertOccurrenceForBackfill(
            request.getId(),
            customer.getId(),
            asset.getId(),
            drone.getId(),
            4,
            inspector.getId(),
            "PAID",
            now);
    UUID paidUnallocatedRefund =
        insertOccurrenceForBackfill(
            request.getId(),
            customer.getId(),
            asset.getId(),
            drone.getId(),
            5,
            inspector.getId(),
            "PAID",
            now);
    UUID paidAllocatedRefund =
        insertOccurrenceForBackfill(
            request.getId(),
            customer.getId(),
            asset.getId(),
            drone.getId(),
            6,
            inspector.getId(),
            "PAID",
            now);
    UUID existingPaid =
        insertOccurrenceForBackfill(
            request.getId(),
            customer.getId(),
            asset.getId(),
            drone.getId(),
            7,
            inspector.getId(),
            "PAID",
            now);

    jdbcTemplate.update(
        """
        INSERT INTO service_refunds (
            occurrence_id, amount, reason, refund_status, initiated_by_user_id, initiated_at)
        VALUES (?, 100000.00, 'Pending refund', 'INITIATED', ?, ?)
        """,
        paidInitiatedRefund,
        customer.getId(),
        java.sql.Timestamp.from(now));
    jdbcTemplate.update(
        """
        INSERT INTO service_refunds (
            occurrence_id, amount, refund_reference, reason, refund_status,
            initiated_by_user_id, initiated_at, completed_by_user_id, completed_at)
        VALUES (?, 100000.00, ?, 'Unallocated refund', 'COMPLETED', ?, ?, ?, ?)
        """,
        paidUnallocatedRefund,
        "REF-UNALLOC-" + suffix,
        customer.getId(),
        java.sql.Timestamp.from(now),
        customer.getId(),
        java.sql.Timestamp.from(now));
    jdbcTemplate.update(
        """
        INSERT INTO service_refunds (
            occurrence_id, amount, refund_reference, reason, refund_status,
            inspector_payout_reduction, platform_commission_adjustment, platform_absorbed_amount,
            allocation_reconciled_by_user_id, allocation_reconciliation_reference,
            allocation_reconciliation_note, allocation_reconciled_at,
            initiated_by_user_id, initiated_at, completed_by_user_id, completed_at)
        VALUES (?, 100000.00, ?, 'Allocated refund', 'COMPLETED',
                100000.00, 0.00, 0.00,
                ?, ?, 'Reconciled', ?, ?, ?, ?, ?)
        """,
        paidAllocatedRefund,
        "REF-ALLOC-" + suffix,
        customer.getId(),
        "REC-" + suffix,
        java.sql.Timestamp.from(now),
        customer.getId(),
        java.sql.Timestamp.from(now),
        customer.getId(),
        java.sql.Timestamp.from(now));

    jdbcTemplate.update(
        """
        INSERT INTO inspector_payouts (
            occurrence_id, inspector_id, payout_status, payout_reference,
            payout_held_for_refund, final_payout_amount, payout_recorded_by_user_id,
            payout_recorded_at)
        VALUES (?, ?, 'PAID', ?, false, 8500000.00, ?, ?)
        """,
        existingPaid,
        inspector.getId(),
        "EXISTING-REF-" + suffix,
        customer.getId(),
        java.sql.Timestamp.from(now));

    String migrationSql =
        new ClassPathResource("db/migration/V117__backfill_missing_inspector_payouts.sql")
            .getContentAsString(StandardCharsets.UTF_8);
    jdbcTemplate.execute(migrationSql);
    jdbcTemplate.execute(migrationSql);

    assertPayoutRow(unpaidAssigned, inspector.getId(), "PENDING", false, null);
    assertPayoutRow(pendingUnassigned, null, "PENDING", false, null);
    assertPayoutRow(paidNoRefund, inspector.getId(), "ELIGIBLE", false, null);
    assertPayoutRow(paidInitiatedRefund, inspector.getId(), "PENDING", true, null);
    assertPayoutRow(paidUnallocatedRefund, inspector.getId(), "PENDING", true, null);
    assertPayoutRow(paidAllocatedRefund, inspector.getId(), "ELIGIBLE", false, null);
    assertPayoutRow(existingPaid, inspector.getId(), "PAID", false, "EXISTING-REF-" + suffix);
  }

  private UUID insertOccurrenceForBackfill(
      UUID requestId,
      UUID customerId,
      UUID assetId,
      UUID droneId,
      int index,
      UUID inspectorId,
      String paymentStatus,
      Instant now) {
    UUID occurrenceId = UUID.randomUUID();
    java.sql.Timestamp ts = java.sql.Timestamp.from(now);
    UUID inspectionId = null;
    UUID assignedDroneId = null;
    if (inspectorId != null) {
      Inspection inspection =
          inspections.saveAndFlush(
              new Inspection(
                  customerId, assetId, inspectorId, droneId, now, now.plusSeconds(3600)));
      inspection.markPartnerAssignment();
      inspections.saveAndFlush(inspection);
      inspectionId = inspection.getId();
      assignedDroneId = droneId;
    }
    jdbcTemplate.update(
        """
        INSERT INTO service_request_occurrences (
            id, request_id, occurrence_index, planned_start_at, planned_end_at,
            status, inspector_id, drone_id, inspection_id, created_at, updated_at, row_version)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
        """,
        occurrenceId,
        requestId,
        index,
        ts,
        java.sql.Timestamp.from(now.plusSeconds(3600)),
        inspectorId == null ? "PENDING_ASSIGNMENT" : "ASSIGNED",
        inspectorId,
        assignedDroneId,
        inspectionId,
        ts,
        ts);
    jdbcTemplate.update(
        """
        INSERT INTO service_invoices (
            occurrence_id, total_price, commission_rate, created_at, updated_at, row_version)
        VALUES (?, 10000000.00, 15.00, ?, ?, 0)
        """,
        occurrenceId,
        ts,
        ts);
    jdbcTemplate.update(
        """
        INSERT INTO service_payments (
            occurrence_id, payment_status, created_at, updated_at, row_version)
        VALUES (?, ?, ?, ?, 0)
        """,
        occurrenceId,
        paymentStatus,
        ts,
        ts);
    return occurrenceId;
  }

  private void assertPayoutRow(
      UUID occurrenceId,
      UUID expectedInspectorId,
      String expectedStatus,
      boolean expectedHeld,
      String expectedRef) {
    var row =
        jdbcTemplate.queryForMap(
            """
            SELECT inspector_id, payout_status, payout_held_for_refund, payout_reference
            FROM inspector_payouts
            WHERE occurrence_id = ?
            """,
            occurrenceId);
    assertThat(row.get("inspector_id")).isEqualTo(expectedInspectorId);
    assertThat(row.get("payout_status")).isEqualTo(expectedStatus);
    assertThat(row.get("payout_held_for_refund")).isEqualTo(expectedHeld);
    assertThat(row.get("payout_reference")).isEqualTo(expectedRef);
  }

  private void assertColumns(String table, String... expectedColumns) {
    var columns =
        jdbcTemplate.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = ?",
            String.class,
            table);
    assertThat(columns).as("columns for %s", table).contains(expectedColumns);
  }
}
