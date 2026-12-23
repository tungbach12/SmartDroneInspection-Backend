package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Settled contract deposit item surfaced inside Customer and Manager payment history ledgers. */
public record ContractDepositHistoryItemResponse(
    UUID requestId,
    String requestDescription,
    UUID assetId,
    String assetName,
    UUID customerId,
    String customerName,
    String currency,
    BigDecimal contractTotalAmount,
    int occurrenceCount,
    BigDecimal depositRate,
    BigDecimal amount,
    String depositMethod,
    String reference,
    String receiptFileName,
    Instant confirmedAt,
    BigDecimal standaloneRefundedAmount) {

  public static ContractDepositHistoryItemResponse from(
      ServiceRequest request, String assetName, String customerName) {
    return from(request, assetName, customerName, null, 1, BigDecimal.ZERO);
  }

  public static ContractDepositHistoryItemResponse from(
      ServiceRequest request,
      String assetName,
      String customerName,
      BigDecimal contractTotalAmount,
      int occurrenceCount,
      BigDecimal standaloneRefundedAmount) {
    return new ContractDepositHistoryItemResponse(
        request.getId(),
        request.getDescription(),
        request.getAssetId(),
        assetName,
        request.getOwnerCustomerId(),
        customerName,
        "VND",
        contractTotalAmount,
        Math.max(1, occurrenceCount),
        request.getDepositRate(),
        request.getDepositAmount(),
        request.getDepositMethod(),
        request.getDepositReference(),
        resolveReceiptFileName(request),
        request.getDepositConfirmedAt(),
        standaloneRefundedAmount);
  }

  private static String resolveReceiptFileName(ServiceRequest request) {
    if (request == null || !request.isDepositPaid()) {
      return request != null ? request.getDepositReceiptFileName() : null;
    }
    String stored = request.getDepositReceiptFileName();
    if (stored != null && !stored.isBlank()) {
      return stored;
    }
    String prefix =
        request.getId() != null ? request.getId().toString().substring(0, 8) : "deposit";
    return "contract-deposit-receipt-" + prefix + ".pdf";
  }
}
