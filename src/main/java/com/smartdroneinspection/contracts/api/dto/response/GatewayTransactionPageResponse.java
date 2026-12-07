package com.smartdroneinspection.contracts.api.dto.response;

import java.util.List;

/** Paginated inbound gateway verification log with outcome summary counts. */
public record GatewayTransactionPageResponse(
    List<GatewayTransactionAuditResponse> items,
    int page,
    int size,
    long totalElements,
    int totalPages,
    long appliedCount,
    long mismatchCount,
    long orderNotFoundCount,
    long rejectedCount,
    long errorCount) {

  public GatewayTransactionPageResponse {
    items = items == null ? List.of() : List.copyOf(items);
  }
}
