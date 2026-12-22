package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public record FinanceHistoryItemResponse(
    UUID occurrenceId,
    UUID requestId,
    UUID inspectionId,
    int occurrenceIndex,
    String requestDescription,
    UUID assetId,
    String assetName,
    UUID counterpartyId,
    String counterpartyName,
    String currency,
    BigDecimal amount,
    String status,
    String paymentMethod,
    String reference,
    Instant confirmedAt) {

  public static FinanceHistoryItemResponse customer(
      ServiceRequestOccurrence occurrence,
      String requestDescription,
      UUID assetId,
      String assetName,
      UUID inspectorId,
      String inspectorName) {
    BigDecimal resolvedAmount =
        occurrence.getCapturedSettlement() != null
            ? occurrence.getCapturedSettlement()
            : occurrence.getRemainingBalanceDue();
    return new FinanceHistoryItemResponse(
        occurrence.getId(),
        occurrence.getRequestId(),
        occurrence.getInspectionId(),
        occurrence.getOccurrenceIndex(),
        requestDescription,
        assetId,
        assetName,
        inspectorId,
        inspectorName,
        occurrence.getCurrency(),
        resolvedAmount,
        occurrence.getSettlementStatus(),
        occurrence.getPaymentMethod(),
        occurrence.getPaymentReference(),
        occurrence.getPaymentConfirmedAt());
  }

  public static FinanceHistoryItemResponse inspector(
      ServiceRequestOccurrence occurrence,
      String requestDescription,
      UUID assetId,
      String assetName,
      UUID customerId,
      String customerName) {
    var payout = occurrence.getPayout();
    boolean settled =
        occurrence.getPayoutStatus() == ServiceRequestOccurrence.OccurrencePayoutStatus.PAID;
    String resolvedReference =
        occurrence.getPayoutReference() != null
            ? occurrence.getPayoutReference()
            : payout == null ? null : payout.getAdvanceReference();
    String resolvedMethod = resolveInspectorPayoutMethod(occurrence, resolvedReference);
    return new FinanceHistoryItemResponse(
        occurrence.getId(),
        occurrence.getRequestId(),
        occurrence.getInspectionId(),
        occurrence.getOccurrenceIndex(),
        requestDescription,
        assetId,
        assetName,
        customerId,
        customerName,
        occurrence.getCurrency(),
        settled ? occurrence.getFinalPayoutAmount() : occurrence.getPayoutAdvanceAmount(),
        settled ? "PAID" : "ADVANCED",
        resolvedMethod,
        resolvedReference,
        occurrence.getPayoutRecordedAt() != null
            ? occurrence.getPayoutRecordedAt()
            : payout == null ? null : payout.getAdvanceRecordedAt());
  }

  public static String resolveInspectorPayoutMethod(
      ServiceRequestOccurrence occurrence, String reference) {
    if (occurrence.getPayout() != null && occurrence.getPayout().getTransferMethod() != null)
      return occurrence.getPayout().getTransferMethod();
    if (occurrence.getPayoutOrderCode() != null
        || (reference != null && reference.toUpperCase(Locale.ROOT).startsWith("SEPAY"))) {
      return "SEPAY";
    }
    if (occurrence.getPayoutAdvanceAmount().signum() > 0) {
      return "MANUAL_WIRE";
    }
    return occurrence.getPaymentMethod();
  }
}
