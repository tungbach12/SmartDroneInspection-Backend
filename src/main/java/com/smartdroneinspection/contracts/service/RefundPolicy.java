package com.smartdroneinspection.contracts.service;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

public record RefundPolicy(
    long id, Instant effectiveAt, Instant createdAt, UUID actor, String note, Rules rules) {
  public record Rules(
      @Min(1) @Max(365) int paymentDays,
      @Min(1) @Max(365) int depositDays,
      @Min(1) @Max(365) int reviewDays,
      @Min(0) @Max(100) int paymentPercent,
      @Min(0) @Max(100) int depositPercent,
      @Min(0)
          @tools.jackson.databind.annotation.JsonDeserialize(using = WholeNumberDeserializer.class)
          @Max(999999999999999L)
          long ceiling,
      boolean allowPartial,
      boolean allowDeposit,
      boolean alerts,
      boolean includeDeposit) {}

  public long limit(boolean deposit, long collected, long returned) {
    if (deposit && !rules.allowDeposit()) return 0;
    long cap = collected * (deposit ? rules.depositPercent() : rules.paymentPercent()) / 100;
    if (rules.ceiling() > 0) cap = Math.min(cap, rules.ceiling());
    return Math.max(0, cap - returned);
  }

  public Instant deadline(boolean deposit, Instant paid) {
    return paid.plus(deposit ? rules.depositDays() : rules.paymentDays(), ChronoUnit.DAYS);
  }

  public boolean accepts(long amount, long available, Instant now, Instant deadline) {
    return amount > 0
        && amount <= available
        && (rules.allowPartial() || amount == available)
        && !now.isAfter(deadline);
  }
}
