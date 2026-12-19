package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.events.PaymentOverdueEvent.AdvanceStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record CollectionResponse(
    int daysOverdue,
    boolean manualReconciliation,
    AdvanceStatus advanceStatus,
    String orderCode,
    List<Entry> history) {
  public record Entry(
      Instant at, String plan, String owner, LocalDate nextReview, boolean manual) {}
}
