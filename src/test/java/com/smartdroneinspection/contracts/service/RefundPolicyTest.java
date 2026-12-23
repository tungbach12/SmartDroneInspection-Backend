package com.smartdroneinspection.contracts.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class RefundPolicyTest {
  @Test
  void integerInput() {
    var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
    var reject =
        mapper.readValue(
            "{\"action\":\"REJECT\",\"note\":\"Test\"}", RefundReviewService.Decision.class);
    assertEquals(0L, reject.amount());
    assertThrows(
        tools.jackson.core.JacksonException.class,
        () ->
            mapper.readValue(
                "{\"action\":\"APPROVE\",\"amount\":1.5}", RefundReviewService.Decision.class));
  }

  @Test
  void limitsAndDeadline() {
    Instant now = Instant.parse("2026-10-01T00:00:00Z");
    var p =
        new RefundPolicy(
            1,
            now,
            now,
            null,
            "QA",
            new RefundPolicy.Rules(7, 7, 3, 100, 50, 0, true, true, true, true));
    assertEquals(8000000, p.limit(false, 11000000, 3000000));
    assertEquals(1650000, p.limit(true, 3300001, 0));
    var end = p.deadline(false, now);
    assertEquals(now.plus(Duration.ofDays(7)), end);
    assertTrue(p.accepts(1, 1, end, end));
    assertFalse(p.accepts(1, 1, end.plusSeconds(1), end));
    assertFalse(p.accepts(2, 1, end, end));
  }
}
