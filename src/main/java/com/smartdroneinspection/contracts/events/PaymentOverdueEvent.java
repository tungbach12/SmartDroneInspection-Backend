package com.smartdroneinspection.contracts.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentOverdueEvent(
    UUID occurrenceId,
    UUID requestId,
    int occurrenceIndex,
    UUID inspectionId,
    UUID ownerCustomerId,
    UUID managerId,
    Instant paymentDueAt,
    BigDecimal balance,
    int days,
    UUID inspectorId,
    AdvanceStatus advanceStatus,
    Long orderCode,
    BigDecimal advanceDue) {
  public enum AdvanceStatus {
    NONE,
    HELD,
    MISSING_BANK,
    CONFLICT,
    PENDING,
    READY
  }
}
