package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.api.dto.response.ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem;
import com.smartdroneinspection.contracts.api.dto.response.ManagerFinanceHistoryResponse.ManagerFinanceSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CashLedgerResponse(
    ManagerFinanceSummary summary,
    BigDecimal commissionBase,
    java.util.Map<String, Long> counts,
    List<String> methods,
    List<Movement> movements,
    int totalElements,
    int page,
    int size) {
  public record Movement(
      String kind,
      Instant at,
      String reference,
      String method,
      BigDecimal amount,
      ManagerFinanceHistoryItem item,
      ContractDepositHistoryItemResponse deposit,
      boolean hasProof) {
    public UUID requestId() {
      return item != null ? item.requestId() : deposit.requestId();
    }

    public boolean incoming() {
      return kind.equals("SETTLEMENT") || kind.equals("DEPOSIT");
    }
  }
}
