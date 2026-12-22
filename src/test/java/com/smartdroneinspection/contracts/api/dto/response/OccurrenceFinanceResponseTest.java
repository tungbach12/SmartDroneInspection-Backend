package com.smartdroneinspection.contracts.api.dto.response;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.contracts.domain.InspectorReceivable;
import com.smartdroneinspection.contracts.domain.ServiceRefund;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.repository.InspectorReceivableRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class OccurrenceFinanceResponseTest {

  private static final BigDecimal TOTAL = new BigDecimal("1000000.00");

  @Test
  void legacyInvoiceCanBeSettledAndReadWithoutInventingAnInspectorPayout() {
    Instant start = Instant.parse("2027-01-01T08:00:00Z");
    var occurrence =
        new ServiceRequestOccurrence(UUID.randomUUID(), 1, start, start.plusSeconds(3600));
    occurrence.snapshotFinance(TOTAL, new BigDecimal("15"));
    occurrence.acceptReport();
    ReflectionTestUtils.setField(occurrence, "payout", null);

    occurrence.confirmPayment("LEGACY-WIRE", TOTAL, UUID.randomUUID());

    var finance =
        OccurrenceFinanceResponse.forManager(occurrence, mock(InspectorReceivableRepository.class));
    assertThat(finance.paymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAID);
    assertThat(finance.payout()).isNull();
    assertThat(ServiceRequestOccurrenceResponse.from(occurrence).payout()).isNull();
    var summary = ManagerFinanceHistoryResponse.summarize(List.of(occurrence));
    assertThat(summary.totalCustomerPaid()).isEqualByComparingTo(TOTAL);
    assertThat(summary.paidInspectorPayout()).isZero();
    assertThat(summary.pendingInspectorPayout()).isZero();
  }

  @Test
  void legacyPaidPayoutWithoutAnAmountDoesNotBecomeAnAdvanceOrInventCash() {
    var occurrence = paidFixture().occurrence();
    ReflectionTestUtils.setField(occurrence.getPayout(), "finalPayoutAmount", null);

    var item = FinanceHistoryItemResponse.inspector(occurrence, null, null, null, null, null);
    assertThat(item.status()).isEqualTo("PAID");
    assertThat(item.amount()).isNull();
    assertThat(ManagerFinanceHistoryResponse.summarize(List.of(occurrence)).paidInspectorPayout())
        .isZero();
  }

  @Test
  void managerViewIncludesRefundsReceivablesAndPayoutBreakdown() {
    Fixture fixture = paidFixture();

    OccurrenceFinanceResponse response =
        OccurrenceFinanceResponse.forManager(fixture.occurrence(), fixture.receivables());

    assertThat(response.occurrenceId()).isEqualTo(fixture.occurrence().getId());
    assertThat(response.currency()).isEqualTo("VND");
    assertThat(response.commissionAmount()).isEqualByComparingTo("150000.00");
    assertThat(response.inspectorNetPayout()).isEqualByComparingTo("850000.00");
    assertThat(response.paymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAID);
    assertThat(response.payoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(response.refunds()).hasSize(1);
    assertThat(response.refunds().getFirst().status()).isEqualTo("COMPLETED");
    assertThat(response.inspectorReceivables()).hasSize(1);
    assertThat(response.inspectorReceivables().getFirst().recoveries()).hasSize(1);
    assertThat(response.invoice().totalPrice()).isEqualByComparingTo(TOTAL);
    assertThat(response.payment().method()).isEqualTo("SEPAY");
    assertThat(response.payout().heldForRefund()).isFalse();
  }

  @Test
  void customerViewMasksInternalCommissionAndPayoutDetails() {
    Fixture fixture = paidFixture();

    OccurrenceFinanceResponse response =
        OccurrenceFinanceResponse.forCustomer(fixture.occurrence());

    assertThat(response.commissionRate()).isNull();
    assertThat(response.commissionAmount()).isNull();
    assertThat(response.inspectorNetPayout()).isNull();
    assertThat(response.inspectorReceivables()).isEmpty();
    assertThat(response.payout()).isNull();
    assertThat(response.invoice().commissionRate()).isNull();
    assertThat(response.payment().reference()).isNull();
    assertThat(response.refunds()).hasSize(1);
    assertThat(response.refunds().getFirst().requestReference()).isNull();
  }

  @Test
  void inspectorViewShowsCommissionAndPayoutButHidesReviewerAndReceivables() {
    Fixture fixture = paidFixture();

    OccurrenceFinanceResponse response =
        OccurrenceFinanceResponse.forInspector(fixture.occurrence());

    assertThat(response.commissionAmount()).isEqualByComparingTo("150000.00");
    assertThat(response.inspectorNetPayout()).isEqualByComparingTo("850000.00");
    assertThat(response.reportAcceptedByUserId()).isNull();
    assertThat(response.paymentConfirmedByUserId()).isNull();
    assertThat(response.payoutRecordedByUserId()).isNull();
    assertThat(response.inspectorReceivables()).isEmpty();
    assertThat(response.payment()).isNull();
    assertThat(response.refundedAmount()).isNull();
    assertThat(response.refunds()).isEmpty();
    assertThat(response.payout()).isNotNull();
    assertThat(response.payout().recordedByUserId()).isNull();
    assertThat(response.inspectionId()).isEqualTo(fixture.occurrence().getInspectionId());
  }

  @Test
  void inspectorOverdueSepayAdvancePayoutReportsSepayMethodAndInspectionId() {
    Instant start = Instant.parse("2027-01-01T08:00:00Z");
    var occurrence =
        new ServiceRequestOccurrence(UUID.randomUUID(), 1, start, start.plusSeconds(3600));
    ReflectionTestUtils.setField(occurrence, "id", UUID.randomUUID());
    occurrence.snapshotFinance(TOTAL, new BigDecimal("15.00"));
    UUID inspectorId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    occurrence.assign(inspectorId, UUID.randomUUID(), inspectionId, UUID.randomUUID());
    occurrence.acceptReport(UUID.randomUUID(), UUID.randomUUID());
    ReflectionTestUtils.setField(
        occurrence.getPayment(), "paymentDueAt", Instant.parse("2020-01-01T00:00:00Z"));
    occurrence.assignSepayPayoutOrder(2001781611L);
    occurrence.confirmOverdueAdvancePayout(
        "SEPAY-2001781611",
        "Platform advance payout for overdue Customer payment",
        UUID.randomUUID());

    var item = FinanceHistoryItemResponse.inspector(occurrence, null, null, null, null, null);
    assertThat(item.paymentMethod()).isEqualTo("SEPAY");
    assertThat(item.inspectionId()).isEqualTo(inspectionId);

    var detail = OccurrenceFinanceResponse.forInspector(occurrence);
    assertThat(detail.inspectionId()).isEqualTo(inspectionId);
    assertThat(detail.payout()).isNotNull();
    assertThat(detail.payout().method()).isEqualTo("SEPAY");
  }

  private static Fixture paidFixture() {
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            UUID.randomUUID(),
            1,
            Instant.parse("2027-01-01T08:00:00Z"),
            Instant.parse("2027-01-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", UUID.randomUUID());
    occurrence.snapshotFinance(TOTAL, new BigDecimal("15.00"));
    UUID inspectorId = UUID.randomUUID();
    occurrence.assign(inspectorId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    occurrence.acceptReport(UUID.randomUUID(), UUID.randomUUID());
    UUID managerId = UUID.randomUUID();
    occurrence.assignSepayOrder(1001L);
    occurrence.confirmOnlinePayment("SEPAY-1", TOTAL, "SEPAY");
    occurrence.recordPayout("PAYOUT-1", managerId);

    ServiceRefund refund =
        occurrence.initiateRefund(
            new BigDecimal("100.00"),
            "REFUND-REQ-1",
            "Service adjustment",
            new BigDecimal("100.00"),
            BigDecimal.ZERO,
            managerId);
    ReflectionTestUtils.setField(refund, "id", UUID.randomUUID());
    InspectorReceivableRepository completionRepository = mock(InspectorReceivableRepository.class);
    when(completionRepository.findByRefundId(refund.getId())).thenReturn(Optional.empty());
    occurrence.completeRefund(
        refund.getId(),
        new BigDecimal("100.00"),
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        "REFUND-TX-1",
        managerId,
        completionRepository);

    InspectorReceivable receivable =
        new InspectorReceivable(
            refund.getId(),
            occurrence,
            inspectorId,
            new BigDecimal("100.00"),
            "REFUND-REQ-1",
            "Inspector payout recovery",
            managerId);
    receivable.recordRecovery(new BigDecimal("40.00"), "RECOVERY-1", "Partial recovery", managerId);

    InspectorReceivableRepository receivables = mock(InspectorReceivableRepository.class);
    when(receivables.findAllByOccurrenceId(occurrence.getId())).thenReturn(List.of(receivable));
    return new Fixture(occurrence, receivables);
  }

  @Test
  void serviceRequestOccurrenceForCustomerMasksInternalCommissionAndPayout() {
    Fixture fixture = paidFixture();
    ServiceRequestOccurrenceResponse masked =
        ServiceRequestOccurrenceResponse.from(fixture.occurrence()).forCustomer();

    assertThat(masked.totalPrice()).isEqualByComparingTo(TOTAL);
    assertThat(masked.commissionRate()).isNull();
    assertThat(masked.commissionAmount()).isNull();
    assertThat(masked.inspectorNetPayout()).isNull();
    assertThat(masked.remainingInspectorNetPayout()).isNull();
    assertThat(masked.payoutStatus()).isNull();
    assertThat(masked.payoutRecordedAt()).isNull();
    assertThat(masked.payout()).isNull();
    assertThat(masked.invoice()).isNotNull();
    assertThat(masked.invoice().commissionRate()).isNull();
  }

  private record Fixture(
      ServiceRequestOccurrence occurrence, InspectorReceivableRepository receivables) {}
}
