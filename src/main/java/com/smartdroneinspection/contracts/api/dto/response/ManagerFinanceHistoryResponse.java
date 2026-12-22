package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRefund;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ManagerFinanceHistoryResponse(
    ManagerFinanceSummary summary,
    List<ManagerFinanceHistoryItem> content,
    Map<UUID, String> customerAvatarUrls,
    long totalElements,
    int page,
    int size,
    List<ContractDepositHistoryItemResponse> contractDeposits) {

  public ManagerFinanceHistoryResponse {
    content = content == null ? List.of() : List.copyOf(content);
    customerAvatarUrls = customerAvatarUrls == null ? Map.of() : Map.copyOf(customerAvatarUrls);
    contractDeposits = contractDeposits == null ? List.of() : List.copyOf(contractDeposits);
  }

  public ManagerFinanceHistoryResponse(
      ManagerFinanceSummary summary,
      List<ManagerFinanceHistoryItem> content,
      Map<UUID, String> customerAvatarUrls,
      long totalElements,
      int page,
      int size) {
    this(summary, content, customerAvatarUrls, totalElements, page, size, List.of());
  }

  public record ManagerFinanceSummary(
      String currency,
      long transactionCount,
      BigDecimal totalCustomerPaid,
      BigDecimal totalRefunded,
      BigDecimal netPlatformInflow,
      BigDecimal totalCommissionEarned,
      BigDecimal totalInspectorNetPayout,
      BigDecimal paidInspectorPayout,
      BigDecimal pendingInspectorPayout,
      BigDecimal totalDepositCollected,
      BigDecimal totalSettlementCollected,
      BigDecimal unrecoveredAdvanceTotal) {

    @com.fasterxml.jackson.annotation.JsonProperty("cashBalance")
    public BigDecimal cashBalance() {
      return totalCustomerPaid.subtract(totalRefunded).subtract(paidInspectorPayout);
    }

    @com.fasterxml.jackson.annotation.JsonProperty("afterInspectorObligations")
    public BigDecimal afterInspectorObligations() {
      return cashBalance().subtract(pendingInspectorPayout);
    }

    public ManagerFinanceSummary(
        String currency,
        long transactionCount,
        BigDecimal totalCustomerPaid,
        BigDecimal totalRefunded,
        BigDecimal netPlatformInflow,
        BigDecimal totalCommissionEarned,
        BigDecimal totalInspectorNetPayout,
        BigDecimal paidInspectorPayout,
        BigDecimal pendingInspectorPayout,
        BigDecimal totalDepositCollected,
        BigDecimal totalSettlementCollected) {
      this(
          currency,
          transactionCount,
          totalCustomerPaid,
          totalRefunded,
          netPlatformInflow,
          totalCommissionEarned,
          totalInspectorNetPayout,
          paidInspectorPayout,
          pendingInspectorPayout,
          totalDepositCollected,
          totalSettlementCollected,
          BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
    }

    public ManagerFinanceSummary(
        String currency,
        long transactionCount,
        BigDecimal totalCustomerPaid,
        BigDecimal totalRefunded,
        BigDecimal netPlatformInflow,
        BigDecimal totalCommissionEarned,
        BigDecimal totalInspectorNetPayout,
        BigDecimal paidInspectorPayout,
        BigDecimal pendingInspectorPayout) {
      this(
          currency,
          transactionCount,
          totalCustomerPaid,
          totalRefunded,
          netPlatformInflow,
          totalCommissionEarned,
          totalInspectorNetPayout,
          paidInspectorPayout,
          pendingInspectorPayout,
          BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
          nonNullZero(totalCustomerPaid),
          BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
    }
  }

  public record ManagerFinanceHistoryItem(
      UUID occurrenceId,
      UUID requestId,
      int occurrenceIndex,
      String requestDescription,
      UUID assetId,
      String assetName,
      UUID customerId,
      String customerName,
      UUID inspectorId,
      String inspectorName,
      String currency,
      BigDecimal customerPaidAmount,
      BigDecimal totalContractValue,
      BigDecimal depositAllocatedAmount,
      BigDecimal settlementPaidAmount,
      BigDecimal commissionRate,
      BigDecimal commissionAmount,
      BigDecimal netCommissionAmount,
      BigDecimal inspectorNetPayout,
      BigDecimal refundedAmount,
      BigDecimal netPlatformInflow,
      String paymentStatus,
      String paymentMethod,
      String paymentReference,
      Instant paymentConfirmedAt,
      String payoutStatus,
      String payoutReference,
      Instant payoutRecordedAt,
      Instant payoutUpdatedAt,
      BigDecimal payoutAdvanceAmount,
      BigDecimal payoutAdvanceRecoveredAmount,
      boolean payoutAdvanced) {

    public ManagerFinanceHistoryItem(
        UUID occurrenceId,
        UUID requestId,
        int occurrenceIndex,
        String requestDescription,
        UUID assetId,
        String assetName,
        UUID customerId,
        String customerName,
        UUID inspectorId,
        String inspectorName,
        String currency,
        BigDecimal customerPaidAmount,
        BigDecimal totalContractValue,
        BigDecimal depositAllocatedAmount,
        BigDecimal settlementPaidAmount,
        BigDecimal commissionRate,
        BigDecimal commissionAmount,
        BigDecimal netCommissionAmount,
        BigDecimal inspectorNetPayout,
        BigDecimal refundedAmount,
        BigDecimal netPlatformInflow,
        String paymentStatus,
        String paymentMethod,
        String paymentReference,
        Instant paymentConfirmedAt,
        String payoutStatus,
        String payoutReference,
        Instant payoutRecordedAt,
        Instant payoutUpdatedAt) {
      this(
          occurrenceId,
          requestId,
          occurrenceIndex,
          requestDescription,
          assetId,
          assetName,
          customerId,
          customerName,
          inspectorId,
          inspectorName,
          currency,
          customerPaidAmount,
          totalContractValue,
          depositAllocatedAmount,
          settlementPaidAmount,
          commissionRate,
          commissionAmount,
          netCommissionAmount,
          inspectorNetPayout,
          refundedAmount,
          netPlatformInflow,
          paymentStatus,
          paymentMethod,
          paymentReference,
          paymentConfirmedAt,
          payoutStatus,
          payoutReference,
          payoutRecordedAt,
          payoutUpdatedAt,
          BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
          BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
          false);
    }

    public ManagerFinanceHistoryItem(
        UUID occurrenceId,
        UUID requestId,
        int occurrenceIndex,
        String requestDescription,
        UUID assetId,
        String assetName,
        UUID customerId,
        String customerName,
        UUID inspectorId,
        String inspectorName,
        String currency,
        BigDecimal customerPaidAmount,
        BigDecimal commissionRate,
        BigDecimal commissionAmount,
        BigDecimal netCommissionAmount,
        BigDecimal inspectorNetPayout,
        BigDecimal refundedAmount,
        BigDecimal netPlatformInflow,
        String paymentStatus,
        String paymentMethod,
        String paymentReference,
        Instant paymentConfirmedAt,
        String payoutStatus,
        String payoutReference,
        Instant payoutRecordedAt,
        Instant payoutUpdatedAt) {
      this(
          occurrenceId,
          requestId,
          occurrenceIndex,
          requestDescription,
          assetId,
          assetName,
          customerId,
          customerName,
          inspectorId,
          inspectorName,
          currency,
          customerPaidAmount,
          customerPaidAmount,
          BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
          customerPaidAmount,
          commissionRate,
          commissionAmount,
          netCommissionAmount,
          inspectorNetPayout,
          refundedAmount,
          netPlatformInflow,
          paymentStatus,
          paymentMethod,
          paymentReference,
          paymentConfirmedAt,
          payoutStatus,
          payoutReference,
          payoutRecordedAt,
          payoutUpdatedAt);
    }

    public static ManagerFinanceHistoryItem from(
        ServiceRequestOccurrence occurrence,
        String requestDescription,
        UUID assetId,
        String assetName,
        UUID customerId,
        String customerName,
        UUID inspectorId,
        String inspectorName) {
      BigDecimal totalContract = nonNullZero(occurrence.getTotalPrice());
      BigDecimal depositAllocated =
          occurrence.isDepositPaid() && occurrence.getDepositAmount() != null
              ? nonNullZero(occurrence.getDepositAmount())
              : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      BigDecimal settlementPaid =
          occurrence.getPaymentStatus() == ServiceRequestOccurrence.OccurrencePaymentStatus.PAID
              ? nonNullZero(occurrence.getCapturedSettlement())
              : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      BigDecimal refunded = nonNullZero(occurrence.getRefundedAmount());
      BigDecimal netInflow = settlementPaid.subtract(refunded).max(BigDecimal.ZERO);
      BigDecimal grossCommission = nonNullZero(occurrence.getCommissionAmount());
      BigDecimal commissionReduction = completedCommissionReduction(occurrence);
      BigDecimal netCommission = grossCommission.subtract(commissionReduction).max(BigDecimal.ZERO);
      var payout = occurrence.getPayout();
      BigDecimal inspectorNet = payout == null ? null : resolveInspectorNetPayout(occurrence);
      Instant payoutUpdatedAt = payout == null ? null : payout.getUpdatedAt();
      BigDecimal advanceAmount =
          nonNullZero(occurrence.getPayoutAdvanceAmount()).setScale(2, RoundingMode.HALF_UP);
      BigDecimal advanceRecovered =
          nonNullZero(occurrence.getPayoutAdvanceRecoveredAmount())
              .setScale(2, RoundingMode.HALF_UP);

      return new ManagerFinanceHistoryItem(
          occurrence.getId(),
          occurrence.getRequestId(),
          occurrence.getOccurrenceIndex(),
          requestDescription,
          assetId,
          assetName,
          customerId,
          customerName,
          inspectorId,
          inspectorName,
          occurrence.getCurrency(),
          settlementPaid,
          totalContract,
          depositAllocated,
          settlementPaid,
          occurrence.getCommissionRate(),
          grossCommission,
          netCommission,
          inspectorNet,
          refunded,
          netInflow,
          occurrence.getPaymentStatus().name(),
          occurrence.getPaymentMethod(),
          occurrence.getPaymentReference(),
          occurrence.getPaymentConfirmedAt(),
          payout == null
              ? null
              : occurrence.isPayoutHeldForRefund() ? "HELD" : payout.getPayoutStatus().name(),
          occurrence.getPayoutReference(),
          occurrence.getPayoutRecordedAt(),
          payoutUpdatedAt,
          advanceAmount,
          advanceRecovered,
          advanceAmount.signum() > 0);
    }
  }

  public static BigDecimal resolveInspectorNetPayout(ServiceRequestOccurrence occurrence) {
    if (occurrence.getFinalPayoutAmount() != null) {
      return occurrence.getFinalPayoutAmount().setScale(2, RoundingMode.HALF_UP);
    }
    BigDecimal remaining = occurrence.getRemainingInspectorNetPayout();
    if (remaining != null) {
      return remaining.max(BigDecimal.ZERO);
    }
    return nonNullZero(occurrence.getInspectorNetPayout());
  }

  public static BigDecimal completedCommissionReduction(ServiceRequestOccurrence occurrence) {
    if ("FULL".equals(occurrence.getRefundStatus()))
      return nonNullZero(occurrence.getCommissionAmount());
    BigDecimal reduction = BigDecimal.ZERO;
    for (ServiceRefund refund : occurrence.getRefunds()) {
      if (refund.getStatus() == ServiceRefund.RefundStatus.COMPLETED
          && refund.getPlatformCommissionAdjustment() != null) {
        reduction = reduction.add(refund.getPlatformCommissionAdjustment());
      }
    }
    return reduction.setScale(2, RoundingMode.HALF_UP);
  }

  public static BigDecimal nonNullZero(BigDecimal value) {
    return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : value;
  }

  public static ManagerFinanceSummary summarize(List<ServiceRequestOccurrence> allRecords) {
    return summarize(allRecords, List.of());
  }

  public static ManagerFinanceSummary summarize(
      List<ServiceRequestOccurrence> allRecords,
      List<ContractDepositHistoryItemResponse> paidDeposits) {
    long settlementTransactionCount = 0;
    long depositTransactionCount = 0;
    BigDecimal totalDeposit = BigDecimal.ZERO;
    BigDecimal totalSettlement = BigDecimal.ZERO;
    BigDecimal totalRefunded = BigDecimal.ZERO;
    BigDecimal totalCommission = BigDecimal.ZERO;
    BigDecimal totalInspector = BigDecimal.ZERO;
    BigDecimal paidInspector = BigDecimal.ZERO;
    BigDecimal pendingInspector = BigDecimal.ZERO;
    BigDecimal unrecoveredAdvance = BigDecimal.ZERO;

    if (paidDeposits != null) {
      for (ContractDepositHistoryItemResponse deposit : paidDeposits) {
        if (deposit != null && deposit.amount() != null && deposit.amount().signum() > 0) {
          depositTransactionCount++;
          totalDeposit = totalDeposit.add(deposit.amount());
        }
      }
    }

    for (ServiceRequestOccurrence occ : allRecords) {
      boolean customerPaid =
          occ.getPaymentStatus() == ServiceRequestOccurrence.OccurrencePaymentStatus.PAID;
      if (customerPaid) {
        settlementTransactionCount++;
        BigDecimal settlementPaid = nonNullZero(occ.getCapturedSettlement());
        BigDecimal refunded = nonNullZero(occ.getRefundedAmount());
        BigDecimal grossComm = nonNullZero(occ.getCommissionAmount());
        BigDecimal netComm =
            grossComm.subtract(completedCommissionReduction(occ)).max(BigDecimal.ZERO);
        totalSettlement = totalSettlement.add(settlementPaid);
        totalRefunded = totalRefunded.add(refunded);
        totalCommission = totalCommission.add(netComm);
      }
      if (occ.getPayout() == null) {
        continue;
      }
      BigDecimal inspectorNet = resolveInspectorNetPayout(occ);
      totalInspector = totalInspector.add(inspectorNet);
      BigDecimal advanceAmt = nonNullZero(occ.getPayoutAdvanceAmount());
      BigDecimal recoveredAmt = nonNullZero(occ.getPayoutAdvanceRecoveredAmount());
      unrecoveredAdvance =
          unrecoveredAdvance.add(advanceAmt.subtract(recoveredAmt).max(BigDecimal.ZERO));
      if (occ.getPayoutStatus() == OccurrencePayoutStatus.PAID) {
        paidInspector = paidInspector.add(nonNullZero(occ.getFinalPayoutAmount()));
      } else {
        paidInspector = paidInspector.add(advanceAmt);
        pendingInspector =
            pendingInspector.add(inspectorNet.subtract(advanceAmt).max(BigDecimal.ZERO));
      }
    }

    BigDecimal totalPaid = totalDeposit.add(totalSettlement);
    BigDecimal netInflow = totalPaid.subtract(totalRefunded);
    return new ManagerFinanceSummary(
        "VND",
        depositTransactionCount + settlementTransactionCount,
        totalPaid.setScale(2, RoundingMode.HALF_UP),
        totalRefunded.setScale(2, RoundingMode.HALF_UP),
        netInflow.setScale(2, RoundingMode.HALF_UP),
        totalCommission.setScale(2, RoundingMode.HALF_UP),
        totalInspector.setScale(2, RoundingMode.HALF_UP),
        paidInspector.setScale(2, RoundingMode.HALF_UP),
        pendingInspector.setScale(2, RoundingMode.HALF_UP),
        totalDeposit.setScale(2, RoundingMode.HALF_UP),
        totalSettlement.setScale(2, RoundingMode.HALF_UP),
        unrecoveredAdvance.setScale(2, RoundingMode.HALF_UP));
  }
}
