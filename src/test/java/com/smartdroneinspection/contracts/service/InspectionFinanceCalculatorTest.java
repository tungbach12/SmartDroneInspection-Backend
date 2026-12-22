package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InspectionFinanceCalculatorTest {

  @Test
  @DisplayName("VND commission calculation on full order total and direct inspector net payout")
  void calculatesCommissionAndInspectorPayoutWithoutVatOrTncn() {
    BigDecimal totalPrice = new BigDecimal("11000000.00");
    BigDecimal commissionRate = new BigDecimal("15.00");

    var calc = InspectionFinanceCalculator.calculate(totalPrice, commissionRate);

    // Platform commission = 15% of 11,000,000 = 1,650,000.00
    assertThat(calc.totalPrice()).isEqualByComparingTo("11000000.00");
    assertThat(calc.commissionRate()).isEqualByComparingTo("15.00");
    assertThat(calc.commissionAmount()).isEqualByComparingTo("1650000.00");

    // Inspector net payout = 11,000,000 - 1,650,000 = 9,350,000.00
    assertThat(calc.inspectorNetPayout()).isEqualByComparingTo("9350000.00");
    assertThat(calc.commissionAmount().add(calc.inspectorNetPayout()))
        .isEqualByComparingTo(totalPrice);
  }

  @Test
  @DisplayName("Handles decimal rounding without fractional leakage")
  void handlesDecimalRoundingSafely() {
    BigDecimal totalPrice = new BigDecimal("5555555.00");
    BigDecimal commissionRate = new BigDecimal("12.50");

    var calc = InspectionFinanceCalculator.calculate(totalPrice, commissionRate);
    assertThat(calc.inspectorNetPayout()).isEqualByComparingTo("4861111");
    assertThat(calc.commissionAmount()).isEqualByComparingTo("694444");
    var legacy = InspectionFinanceCalculator.calculate(totalPrice, commissionRate, false);
    assertThat(legacy.inspectorNetPayout()).isEqualByComparingTo("4861110.62");
    var tie =
        InspectionFinanceCalculator.calculate(new BigDecimal("1000010"), new BigDecimal("15"));
    assertThat(tie.inspectorNetPayout()).isEqualByComparingTo("850009");
    assertThat(tie.commissionAmount()).isEqualByComparingTo("150001");

    assertThat(calc.commissionAmount().add(calc.inspectorNetPayout()))
        .isEqualByComparingTo(totalPrice);
  }

  @Test
  @DisplayName("Rejects null or non-positive total price")
  void rejectsInvalidTotalPrice() {
    assertThatThrownBy(
            () -> InspectionFinanceCalculator.calculate(BigDecimal.ZERO, new BigDecimal("15.00")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Total price must be positive");

    assertThatThrownBy(() -> InspectionFinanceCalculator.calculate(null, new BigDecimal("15.00")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("Rejects missing commission rate")
  void rejectsMissingCommissionRate() {
    BigDecimal price = new BigDecimal("10000000.00");
    assertThatThrownBy(() -> InspectionFinanceCalculator.calculate(price, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Commission rate is required");
  }
}
