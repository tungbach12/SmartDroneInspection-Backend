package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.contracts.api.dto.response.ContractDepositHistoryItemResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class CashLedgerTest {
  @Test
  void filterBeforePaginationAndUseLocalDate() {
    var deposits = new ArrayList<ContractDepositHistoryItemResponse>();
    for (int i = 0; i < 125; i++) {
      deposits.add(
          new ContractDepositHistoryItemResponse(
              UUID.randomUUID(),
              "request",
              null,
              "Asset",
              null,
              "Customer",
              "VND",
              new BigDecimal("11000000"),
              1,
              new BigDecimal("30"),
              new BigDecimal("3300000"),
              "SEPAY",
              "PAY-" + i,
              null,
              Instant.parse("2026-12-21T17:30:00Z")));
    }
    var page =
        CashLedger.build(
            List.of(),
            List.of(),
            deposits,
            Set.of(),
            Map.of(
                "kind", "DEPOSIT", "method", "SEPAY", "from", "2026-12-22", "status", "PAID_ONLY"),
            1,
            100);
    assertThat(page.totalElements()).isEqualTo(125);
    assertThat(page.movements()).hasSize(25);
    assertThat(page.summary().totalCustomerPaid()).isEqualByComparingTo("412500000");
    var last =
        CashLedger.build(
            List.of(), List.of(), deposits, Set.of(), Map.of("search", "PAY-124"), 0, 20);
    assertThat(last.summary().totalCustomerPaid()).isEqualByComparingTo("3300000");
    assertThat(last.movements()).hasSize(1);
    var none =
        CashLedger.build(
            List.of(), List.of(), deposits, Set.of(), Map.of("to", "2026-12-21"), 0, 20);
    assertThat(none.summary().totalCustomerPaid()).isZero();
    assertThat(none.movements()).isEmpty();
  }
}
