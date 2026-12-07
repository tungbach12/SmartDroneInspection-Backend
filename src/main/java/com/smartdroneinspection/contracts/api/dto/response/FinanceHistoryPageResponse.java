package com.smartdroneinspection.contracts.api.dto.response;

import java.util.List;

public record FinanceHistoryPageResponse(
    List<FinanceHistoryItemResponse> content,
    long totalElements,
    int page,
    int size,
    List<ContractDepositHistoryItemResponse> contractDeposits,
    List<FinanceHistoryItemResponse> pendingItems) {

  public FinanceHistoryPageResponse {
    content = content == null ? List.of() : List.copyOf(content);
    contractDeposits = contractDeposits == null ? List.of() : List.copyOf(contractDeposits);
    pendingItems = pendingItems == null ? List.of() : List.copyOf(pendingItems);
  }

  public FinanceHistoryPageResponse(
      List<FinanceHistoryItemResponse> content,
      long totalElements,
      int page,
      int size,
      List<ContractDepositHistoryItemResponse> contractDeposits) {
    this(content, totalElements, page, size, contractDeposits, List.of());
  }

  public FinanceHistoryPageResponse(
      List<FinanceHistoryItemResponse> content, long totalElements, int page, int size) {
    this(content, totalElements, page, size, List.of(), List.of());
  }

  public static FinanceHistoryPageResponse of(
      List<FinanceHistoryItemResponse> content, long totalElements, int page, int size) {
    return new FinanceHistoryPageResponse(content, totalElements, page, size, List.of(), List.of());
  }

  public static FinanceHistoryPageResponse of(
      List<FinanceHistoryItemResponse> content,
      long totalElements,
      int page,
      int size,
      List<ContractDepositHistoryItemResponse> contractDeposits) {
    return new FinanceHistoryPageResponse(
        content, totalElements, page, size, contractDeposits, List.of());
  }

  public static FinanceHistoryPageResponse of(
      List<FinanceHistoryItemResponse> content,
      long totalElements,
      int page,
      int size,
      List<ContractDepositHistoryItemResponse> contractDeposits,
      List<FinanceHistoryItemResponse> pendingItems) {
    return new FinanceHistoryPageResponse(
        content, totalElements, page, size, contractDeposits, pendingItems);
  }
}
