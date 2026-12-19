package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus;
import com.smartdroneinspection.shared.DemoClock;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OccurrenceFinanceResponse(
    UUID occurrenceId,
    UUID requestId,
    UUID inspectionId,
    int occurrenceIndex,
    String currency,
    BigDecimal totalPrice,
    BigDecimal commissionRate,
    BigDecimal commissionAmount,
    BigDecimal inspectorNetPayout,
    Instant reportAcceptedAt,
    UUID reportAcceptedByUserId,
    UUID acceptedReportVersionId,
    OccurrencePaymentStatus paymentStatus,
    boolean paymentOverdue,
    String paymentReference,
    BigDecimal paymentAmount,
    BigDecimal refundedAmount,
    String refundStatus,
    java.util.List<RefundSummary> refunds,
    java.util.List<InspectorReceivableSummary> inspectorReceivables,
    Instant paymentConfirmedAt,
    UUID paymentConfirmedByUserId,
    OccurrencePayoutStatus payoutStatus,
    String payoutReference,
    Instant payoutRecordedAt,
    UUID payoutRecordedByUserId,
    ServiceInvoiceSummary invoice,
    ServicePaymentSummary payment,
    InspectorPayoutSummary payout) {

  public record ServiceInvoiceSummary(
      BigDecimal totalPrice, BigDecimal commissionRate, Instant reportAcceptedAt) {}

  public record ServicePaymentSummary(
      OccurrencePaymentStatus status,
      Long gatewayOrderCode,
      String method,
      String reference,
      Instant confirmedAt,
      BigDecimal depositRate,
      BigDecimal depositAmount,
      BigDecimal balanceAmount,
      String depositStatus,
      Instant depositPaidAt) {
    public ServicePaymentSummary(
        OccurrencePaymentStatus status,
        Long gatewayOrderCode,
        String method,
        String reference,
        Instant confirmedAt) {
      this(status, gatewayOrderCode, method, reference, confirmedAt, null, null, null, null, null);
    }
  }

  public record InspectorReceivableSummary(
      UUID id,
      UUID refundId,
      BigDecimal assessedAmount,
      BigDecimal recoveredAmount,
      BigDecimal outstandingAmount,
      String sourceReference,
      String reason,
      java.util.List<InspectorReceivableRecoverySummary> recoveries) {}

  public record InspectorReceivableRecoverySummary(
      UUID id,
      BigDecimal amount,
      String externalReference,
      String note,
      UUID recordedByUserId,
      Instant recordedAt) {}

  public record PayoutAdvanceSummary(
      BigDecimal amount,
      String reference,
      String reason,
      Instant recordedAt,
      UUID recordedByUserId,
      BigDecimal recoveredAmount,
      BigDecimal finalTransferAmount,
      BigDecimal remainingToPay) {}

  public record InspectorPayoutSummary(
      UUID inspectorId,
      OccurrencePayoutStatus status,
      String method,
      String reference,
      Instant recordedAt,
      UUID recordedByUserId,
      boolean heldForRefund,
      BigDecimal finalPayoutAmount,
      String bankName,
      String bankAccountNumber,
      String bankAccountHolder,
      String bankBranch,
      PayoutAdvanceSummary advance) {

    public InspectorPayoutSummary(
        UUID inspectorId,
        OccurrencePayoutStatus status,
        String reference,
        Instant recordedAt,
        UUID recordedByUserId,
        boolean heldForRefund,
        BigDecimal finalPayoutAmount,
        String bankName,
        String bankAccountNumber,
        String bankAccountHolder,
        String bankBranch,
        PayoutAdvanceSummary advance) {
      this(
          inspectorId,
          status,
          null,
          reference,
          recordedAt,
          recordedByUserId,
          heldForRefund,
          finalPayoutAmount,
          bankName,
          bankAccountNumber,
          bankAccountHolder,
          bankBranch,
          advance);
    }

    public InspectorPayoutSummary(
        UUID inspectorId,
        OccurrencePayoutStatus status,
        String reference,
        Instant recordedAt,
        UUID recordedByUserId,
        boolean heldForRefund,
        BigDecimal finalPayoutAmount) {
      this(
          inspectorId,
          status,
          null,
          reference,
          recordedAt,
          recordedByUserId,
          heldForRefund,
          finalPayoutAmount,
          null,
          null,
          null,
          null,
          null);
    }
  }

  public record RefundSummary(
      java.util.UUID id,
      BigDecimal amount,
      String status,
      String requestReference,
      BigDecimal inspectorReceivableAmount,
      BigDecimal platformAbsorbedPlanAmount,
      UUID initiatedByUserId,
      Instant initiatedAt,
      UUID completedByUserId,
      Instant completedAt,
      UUID cancelledByUserId,
      Instant cancelledAt,
      String cancellationReason,
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal platformAbsorbedAmount,
      String reference,
      String reason,
      UUID recordedByUserId,
      UUID allocationReconciledByUserId,
      String allocationReconciliationReference,
      String allocationReconciliationNote,
      Instant allocationReconciledAt,
      Instant recordedAt) {}

  private static ServiceInvoiceSummary invoiceSummary(ServiceRequestOccurrence occurrence) {
    return new ServiceInvoiceSummary(
        occurrence.getTotalPrice(),
        occurrence.getCommissionRate(),
        occurrence.getReportAcceptedAt());
  }

  private static java.util.List<InspectorReceivableSummary> receivableSummaries(
      ServiceRequestOccurrence occurrence,
      com.smartdroneinspection.contracts.repository.InspectorReceivableRepository receivables) {
    return receivables.findAllByOccurrenceId(occurrence.getId()).stream()
        .map(
            receivable ->
                new InspectorReceivableSummary(
                    receivable.getId(),
                    receivable.getRefundId(),
                    receivable.getAssessedAmount(),
                    receivable.getRecoveredAmount(),
                    receivable.getOutstandingAmount(),
                    receivable.getSourceReference(),
                    receivable.getReason(),
                    receivable.getRecoveries().stream()
                        .map(
                            recovery ->
                                new InspectorReceivableRecoverySummary(
                                    recovery.getId(),
                                    recovery.getAmount(),
                                    recovery.getExternalReference(),
                                    recovery.getNote(),
                                    recovery.getRecordedByUserId(),
                                    recovery.getRecordedAt()))
                        .toList()))
        .toList();
  }

  private static java.util.List<RefundSummary> refundSummaries(
      ServiceRequestOccurrence occurrence) {
    return occurrence.getRefunds().stream()
        .map(
            refund ->
                new RefundSummary(
                    refund.getId(),
                    refund.getAmount(),
                    refund.getStatus().name(),
                    refund.getRequestReference(),
                    refund.getInspectorReceivableAmount(),
                    refund.getPlatformAbsorbedPlanAmount(),
                    refund.getInitiatedByUserId(),
                    refund.getInitiatedAt(),
                    refund.getCompletedByUserId(),
                    refund.getCompletedAt(),
                    refund.getCancelledByUserId(),
                    refund.getCancelledAt(),
                    refund.getCancellationReason(),
                    refund.getInspectorPayoutReduction(),
                    refund.getPlatformCommissionAdjustment(),
                    refund.getPlatformAbsorbedAmount(),
                    refund.getReference(),
                    refund.getReason(),
                    refund.getRecordedByUserId(),
                    refund.getAllocationReconciledByUserId(),
                    refund.getAllocationReconciliationReference(),
                    refund.getAllocationReconciliationNote(),
                    refund.getAllocationReconciledAt(),
                    refund.getRecordedAt()))
        .toList();
  }

  private static java.util.List<RefundSummary> customerRefundSummaries(
      ServiceRequestOccurrence occurrence) {
    return occurrence.getRefunds().stream()
        .map(
            refund ->
                new RefundSummary(
                    refund.getId(),
                    refund.getAmount(),
                    refund.getStatus().name(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    refund.getRecordedAt()))
        .toList();
  }

  /**
   * Inspector-scoped refund view: only amounts that affect the Inspector payout/receivable.
   * Platform absorbed amounts, commission adjustments, actor ids, and reconciliation notes are
   * masked.
   */
  private static java.util.List<RefundSummary> inspectorRefundSummaries(
      ServiceRequestOccurrence occurrence) {
    return occurrence.getRefunds().stream()
        .map(
            refund ->
                new RefundSummary(
                    refund.getId(),
                    refund.getAmount(),
                    refund.getStatus().name(),
                    null,
                    refund.getInspectorReceivableAmount(),
                    null,
                    null,
                    refund.getInitiatedAt(),
                    null,
                    refund.getCompletedAt(),
                    null,
                    refund.getCancelledAt(),
                    null,
                    refund.getInspectorPayoutReduction(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    refund.getRecordedAt()))
        .toList();
  }

  private static ServicePaymentSummary paymentSummary(ServiceRequestOccurrence occurrence) {
    return new ServicePaymentSummary(
        occurrence.getPaymentStatus(),
        occurrence.getGatewayOrderCode(),
        occurrence.getPaymentMethod(),
        occurrence.getPaymentReference(),
        occurrence.getPaymentConfirmedAt(),
        occurrence.getDepositRate(),
        occurrence.getDepositAmount(),
        occurrence.getBalanceAmount(),
        occurrence.getDepositStatus(),
        occurrence.getDepositPaidAt());
  }

  static InspectorPayoutSummary payoutSummary(
      ServiceRequestOccurrence occurrence,
      com.smartdroneinspection.users.UserAccess.PayoutBankDetails bankDetails,
      boolean internal) {
    if (occurrence.getPayout() == null) return null;
    var payout = occurrence.getPayout();
    var advance =
        payout.getAdvanceAmount() == null
            ? null
            : new PayoutAdvanceSummary(
                payout.getAdvanceAmount(),
                payout.getAdvanceReference(),
                internal ? payout.getAdvanceReason() : null,
                payout.getAdvanceRecordedAt(),
                internal ? payout.getAdvanceRecordedByUserId() : null,
                internal ? occurrence.getPayoutAdvanceRecoveredAmount() : null,
                payout.getFinalPayoutAmount() == null
                    ? null
                    : payout.getFinalPayoutAmount().subtract(payout.getAdvanceAmount()),
                payout.getFinalPayoutAmount() != null
                    ? BigDecimal.ZERO
                    : occurrence.getInspectorPayoutTransferDue());
    String resolvedPayoutRef =
        occurrence.getPayoutReference() != null
            ? occurrence.getPayoutReference()
            : payout.getAdvanceReference();
    String payoutMethod =
        FinanceHistoryItemResponse.resolveInspectorPayoutMethod(occurrence, resolvedPayoutRef);
    return new InspectorPayoutSummary(
        occurrence.getPayout().getInspectorId(),
        occurrence.getPayoutStatus(),
        payoutMethod,
        occurrence.getPayoutReference(),
        occurrence.getPayoutRecordedAt(),
        occurrence.getPayout().getPayoutRecordedByUserId(),
        occurrence.isPayoutHeldForRefund(),
        occurrence.getPayout().getFinalPayoutAmount(),
        bankDetails != null ? bankDetails.bankName() : null,
        bankDetails != null ? bankDetails.accountNumber() : null,
        bankDetails != null ? bankDetails.accountHolder() : null,
        bankDetails != null ? bankDetails.bankBranch() : null,
        advance);
  }

  /** Full financial view for Managers and Admins. */
  public static OccurrenceFinanceResponse forManager(
      ServiceRequestOccurrence occurrence,
      com.smartdroneinspection.contracts.repository.InspectorReceivableRepository receivables) {
    return forManager(occurrence, receivables, null);
  }

  /** Full financial view for Managers and Admins with Inspector bank details. */
  public static OccurrenceFinanceResponse forManager(
      ServiceRequestOccurrence occurrence,
      com.smartdroneinspection.contracts.repository.InspectorReceivableRepository receivables,
      com.smartdroneinspection.users.UserAccess.PayoutBankDetails bankDetails) {
    return new OccurrenceFinanceResponse(
        occurrence.getId(),
        occurrence.getRequestId(),
        occurrence.getInspectionId(),
        occurrence.getOccurrenceIndex(),
        occurrence.getCurrency(),
        occurrence.getTotalPrice(),
        occurrence.getCommissionRate(),
        occurrence.getCommissionAmount(),
        occurrence.getInspectorNetPayout(),
        occurrence.getReportAcceptedAt(),
        occurrence.getReportAcceptedByUserId(),
        occurrence.getAcceptedReportVersionId(),
        occurrence.getPaymentStatus(),
        occurrence.isPaymentOverdue(DemoClock.now()),
        occurrence.getPaymentReference(),
        occurrence.getPaymentAmount(),
        occurrence.getRefundedAmount(),
        occurrence.getRefundStatus(),
        refundSummaries(occurrence),
        receivableSummaries(occurrence, receivables),
        occurrence.getPaymentConfirmedAt(),
        occurrence.getPaymentConfirmedByUserId(),
        occurrence.getPayoutStatus(),
        occurrence.getPayoutReference(),
        occurrence.getPayoutRecordedAt(),
        occurrence.getPayoutRecordedByUserId(),
        invoiceSummary(occurrence),
        paymentSummary(occurrence),
        payoutSummary(occurrence, bankDetails, true));
  }

  /**
   * Scoped financial view for Customers: shows only agreed order total and payment status. Internal
   * platform commission and inspector payout amounts are strictly masked.
   */
  public static OccurrenceFinanceResponse forCustomer(ServiceRequestOccurrence occurrence) {
    return new OccurrenceFinanceResponse(
        occurrence.getId(),
        occurrence.getRequestId(),
        occurrence.getInspectionId(),
        occurrence.getOccurrenceIndex(),
        occurrence.getCurrency(),
        occurrence.getTotalPrice(),
        null,
        null,
        null,
        occurrence.getReportAcceptedAt(),
        occurrence.getReportAcceptedByUserId(),
        occurrence.getAcceptedReportVersionId(),
        occurrence.getPaymentStatus(),
        occurrence.isPaymentOverdue(DemoClock.now()),
        null,
        occurrence.getPaymentAmount(),
        occurrence.getRefundedAmount(),
        occurrence.getRefundStatus(),
        customerRefundSummaries(occurrence),
        java.util.List.of(),
        occurrence.getPaymentConfirmedAt(),
        null,
        null,
        null,
        null,
        null,
        new ServiceInvoiceSummary(
            occurrence.getTotalPrice(), null, occurrence.getReportAcceptedAt()),
        new ServicePaymentSummary(
            occurrence.getPaymentStatus(),
            occurrence.getGatewayOrderCode(),
            occurrence.getPaymentMethod(),
            null,
            occurrence.getPaymentConfirmedAt(),
            occurrence.getDepositRate(),
            occurrence.getDepositAmount(),
            occurrence.getBalanceAmount(),
            occurrence.getDepositStatus(),
            occurrence.getDepositPaidAt()),
        null);
  }

  /**
   * Scoped financial view for assigned Inspector: shows full order price, platform commission, net
   * payout, and attributable payout status.
   */
  public static OccurrenceFinanceResponse forInspector(ServiceRequestOccurrence occurrence) {
    return forInspector(occurrence, null);
  }

  public static OccurrenceFinanceResponse forInspector(
      ServiceRequestOccurrence occurrence,
      com.smartdroneinspection.users.UserAccess.PayoutBankDetails bankDetails) {
    return new OccurrenceFinanceResponse(
        occurrence.getId(),
        occurrence.getRequestId(),
        occurrence.getInspectionId(),
        occurrence.getOccurrenceIndex(),
        occurrence.getCurrency(),
        occurrence.getTotalPrice(),
        occurrence.getCommissionRate(),
        occurrence.getCommissionAmount(),
        occurrence.getInspectorNetPayout(),
        occurrence.getReportAcceptedAt(),
        null,
        occurrence.getAcceptedReportVersionId(),
        occurrence.getPaymentStatus(),
        occurrence.isPaymentOverdue(DemoClock.now()),
        null,
        occurrence.getPaymentAmount(),
        occurrence.getRefundedAmount(),
        occurrence.getRefundStatus(),
        inspectorRefundSummaries(occurrence),
        java.util.List.of(),
        occurrence.getPaymentConfirmedAt(),
        null,
        occurrence.getPayoutStatus(),
        occurrence.getPayoutReference(),
        occurrence.getPayoutRecordedAt(),
        null,
        invoiceSummary(occurrence),
        new ServicePaymentSummary(
            occurrence.getPaymentStatus(),
            occurrence.getGatewayOrderCode(),
            occurrence.getPaymentMethod(),
            null,
            occurrence.getPaymentConfirmedAt(),
            occurrence.getDepositRate(),
            occurrence.getDepositAmount(),
            occurrence.getBalanceAmount(),
            occurrence.getDepositStatus(),
            occurrence.getDepositPaidAt()),
        payoutSummary(occurrence, bankDetails, false));
  }
}
