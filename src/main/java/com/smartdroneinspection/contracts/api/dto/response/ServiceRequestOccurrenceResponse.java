package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrenceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ServiceRequestOccurrenceResponse(
    UUID id,
    int occurrenceIndex,
    Instant plannedStartAt,
    Instant plannedEndAt,
    OccurrenceStatus status,
    UUID inspectorId,
    UUID droneId,
    UUID inspectionId,
    Instant assignedAt,
    String contractFileName,
    String contractContentType,
    Long contractSizeBytes,
    Instant contractUploadedAt,
    String currency,
    BigDecimal totalPrice,
    BigDecimal depositAllocatedAmount,
    BigDecimal commissionRate,
    BigDecimal commissionAmount,
    BigDecimal inspectorNetPayout,
    BigDecimal remainingInspectorNetPayout,
    OccurrencePaymentStatus paymentStatus,
    Instant paymentConfirmedAt,
    java.math.BigDecimal refundedAmount,
    String refundStatus,
    OccurrencePayoutStatus payoutStatus,
    Instant payoutRecordedAt,
    Instant reportAcceptedAt,
    OccurrenceFinanceResponse.ServiceInvoiceSummary invoice,
    OccurrenceFinanceResponse.ServicePaymentSummary payment,
    OccurrenceFinanceResponse.InspectorPayoutSummary payout,
    /** The assigned Inspector's dispatch answer: PENDING_ACCEPTANCE, ACCEPTED, or DECLINED. */
    String assignmentStatus,
    boolean reassignmentRequired,
    String declineReason,
    Instant acceptanceDeadlineAt,
    Instant lastTimeoutCancelledAt,
    UUID lastTimeoutInspectorId,
    String lastTimeoutInspectorName,
    String inspectorName,
    String droneLabel) {

  public ServiceRequestOccurrenceResponse withAssignmentAcceptance(
      String assignmentStatus, boolean reassignmentRequired, String declineReason) {
    return withAssignmentAcceptance(
        assignmentStatus,
        reassignmentRequired,
        declineReason,
        acceptanceDeadlineAt,
        lastTimeoutInspectorName);
  }

  public ServiceRequestOccurrenceResponse withAssignmentAcceptance(
      String assignmentStatus,
      boolean reassignmentRequired,
      String declineReason,
      Instant acceptanceDeadlineAt,
      String lastTimeoutInspectorName) {
    return new ServiceRequestOccurrenceResponse(
        id,
        occurrenceIndex,
        plannedStartAt,
        plannedEndAt,
        status,
        inspectorId,
        droneId,
        inspectionId,
        assignedAt,
        contractFileName,
        contractContentType,
        contractSizeBytes,
        contractUploadedAt,
        currency,
        totalPrice,
        depositAllocatedAmount,
        commissionRate,
        commissionAmount,
        inspectorNetPayout,
        remainingInspectorNetPayout,
        paymentStatus,
        paymentConfirmedAt,
        refundedAmount,
        refundStatus,
        payoutStatus,
        payoutRecordedAt,
        reportAcceptedAt,
        invoice,
        payment,
        payout,
        assignmentStatus,
        reassignmentRequired,
        declineReason,
        acceptanceDeadlineAt,
        lastTimeoutCancelledAt,
        lastTimeoutInspectorId,
        lastTimeoutInspectorName,
        inspectorName,
        droneLabel);
  }

  public ServiceRequestOccurrenceResponse withAssignedPartnerSummary(
      String inspectorName, String droneLabel) {
    return new ServiceRequestOccurrenceResponse(
        id,
        occurrenceIndex,
        plannedStartAt,
        plannedEndAt,
        status,
        inspectorId,
        droneId,
        inspectionId,
        assignedAt,
        contractFileName,
        contractContentType,
        contractSizeBytes,
        contractUploadedAt,
        currency,
        totalPrice,
        depositAllocatedAmount,
        commissionRate,
        commissionAmount,
        inspectorNetPayout,
        remainingInspectorNetPayout,
        paymentStatus,
        paymentConfirmedAt,
        refundedAmount,
        refundStatus,
        payoutStatus,
        payoutRecordedAt,
        reportAcceptedAt,
        invoice,
        payment,
        payout,
        assignmentStatus,
        reassignmentRequired,
        declineReason,
        acceptanceDeadlineAt,
        lastTimeoutCancelledAt,
        lastTimeoutInspectorId,
        lastTimeoutInspectorName,
        inspectorName,
        droneLabel);
  }

  public ServiceRequestOccurrenceResponse withPayoutBankDetails(
      com.smartdroneinspection.users.UserAccess.PayoutBankDetails bankDetails) {
    if (bankDetails == null || payout == null) {
      return this;
    }
    return new ServiceRequestOccurrenceResponse(
        id,
        occurrenceIndex,
        plannedStartAt,
        plannedEndAt,
        status,
        inspectorId,
        droneId,
        inspectionId,
        assignedAt,
        contractFileName,
        contractContentType,
        contractSizeBytes,
        contractUploadedAt,
        currency,
        totalPrice,
        depositAllocatedAmount,
        commissionRate,
        commissionAmount,
        inspectorNetPayout,
        remainingInspectorNetPayout,
        paymentStatus,
        paymentConfirmedAt,
        refundedAmount,
        refundStatus,
        payoutStatus,
        payoutRecordedAt,
        reportAcceptedAt,
        invoice,
        payment,
        new OccurrenceFinanceResponse.InspectorPayoutSummary(
            payout.inspectorId(),
            payout.status(),
            payout.reference(),
            payout.recordedAt(),
            payout.recordedByUserId(),
            payout.heldForRefund(),
            payout.finalPayoutAmount(),
            bankDetails.bankName(),
            bankDetails.accountNumber(),
            bankDetails.accountHolder(),
            bankDetails.bankBranch()),
        assignmentStatus,
        reassignmentRequired,
        declineReason,
        acceptanceDeadlineAt,
        lastTimeoutCancelledAt,
        lastTimeoutInspectorId,
        lastTimeoutInspectorName,
        inspectorName,
        droneLabel);
  }

  public static ServiceRequestOccurrenceResponse from(ServiceRequestOccurrence occurrence) {
    return from(occurrence, null);
  }

  public static ServiceRequestOccurrenceResponse from(
      ServiceRequestOccurrence occurrence, ServiceRequest request) {
    return new ServiceRequestOccurrenceResponse(
        occurrence.getId(),
        occurrence.getOccurrenceIndex(),
        occurrence.getPlannedStartAt(),
        occurrence.getPlannedEndAt(),
        occurrence.getStatus(),
        occurrence.getInspectorId(),
        occurrence.getDroneId(),
        occurrence.getInspectionId(),
        occurrence.getAssignedAt(),
        request != null ? request.getContractFileName() : null,
        request != null ? request.getContractContentType() : null,
        request != null ? request.getContractSizeBytes() : null,
        request != null ? request.getContractUploadedAt() : null,
        occurrence.getCurrency(),
        occurrence.getTotalPrice(),
        occurrence.getDepositAllocatedAmount(),
        occurrence.getCommissionRate(),
        occurrence.getCommissionAmount(),
        occurrence.getInspectorNetPayout(),
        occurrence.getRemainingInspectorNetPayout(),
        occurrence.getPaymentStatus(),
        occurrence.getPaymentConfirmedAt(),
        occurrence.getRefundedAmount(),
        occurrence.getRefundStatus(),
        occurrence.getPayoutStatus(),
        occurrence.getPayoutRecordedAt(),
        occurrence.getReportAcceptedAt(),
        new OccurrenceFinanceResponse.ServiceInvoiceSummary(
            occurrence.getTotalPrice(),
            occurrence.getCommissionRate(),
            occurrence.getReportAcceptedAt()),
        new OccurrenceFinanceResponse.ServicePaymentSummary(
            occurrence.getPaymentStatus(),
            occurrence.getGatewayOrderCode(),
            occurrence.getPaymentMethod(),
            occurrence.getPaymentReference(),
            occurrence.getPaymentConfirmedAt(),
            occurrence.getDepositRate(),
            occurrence.getDepositAmount(),
            occurrence.getBalanceAmount(),
            occurrence.getDepositStatus(),
            occurrence.getDepositPaidAt()),
        new OccurrenceFinanceResponse.InspectorPayoutSummary(
            occurrence.getPayout().getInspectorId(),
            occurrence.getPayoutStatus(),
            occurrence.getPayoutReference(),
            occurrence.getPayoutRecordedAt(),
            occurrence.getPayout().getPayoutRecordedByUserId(),
            occurrence.isPayoutHeldForRefund(),
            occurrence.getPayout().getFinalPayoutAmount()),
        null,
        false,
        null,
        null,
        occurrence.getLastTimeoutCancelledAt(),
        occurrence.getLastTimeoutInspectorId(),
        null,
        null,
        null);
  }

  /**
   * Returns a Customer-safe view masking internal commission and Inspector payout fields (FE-05 /
   * FE-22).
   */
  public ServiceRequestOccurrenceResponse forCustomer() {
    OccurrenceFinanceResponse.ServiceInvoiceSummary maskedInvoice =
        invoice == null
            ? null
            : new OccurrenceFinanceResponse.ServiceInvoiceSummary(
                invoice.totalPrice(), null, invoice.reportAcceptedAt());
    return new ServiceRequestOccurrenceResponse(
        id,
        occurrenceIndex,
        plannedStartAt,
        plannedEndAt,
        status,
        inspectorId,
        droneId,
        inspectionId,
        assignedAt,
        contractFileName,
        contractContentType,
        contractSizeBytes,
        contractUploadedAt,
        currency,
        totalPrice,
        depositAllocatedAmount,
        null,
        null,
        null,
        null,
        paymentStatus,
        paymentConfirmedAt,
        refundedAmount,
        refundStatus,
        null,
        null,
        reportAcceptedAt,
        maskedInvoice,
        payment,
        null,
        assignmentStatus,
        reassignmentRequired,
        declineReason,
        acceptanceDeadlineAt,
        lastTimeoutCancelledAt,
        lastTimeoutInspectorId,
        lastTimeoutInspectorName,
        inspectorName,
        droneLabel);
  }
}
