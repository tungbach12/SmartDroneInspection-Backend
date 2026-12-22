package com.smartdroneinspection.contracts.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Decimal arithmetic for inspection service commission-only settlement breakdown.
 *
 * <p>Platform commission is calculated directly on the agreed contract total ({@code totalPrice}).
 * Inspector net payout is {@code totalPrice - commissionAmount}.
 */
public final class InspectionFinanceCalculator {

  private InspectionFinanceCalculator() {}

  public static FinanceCalculation calculate(
      BigDecimal totalPrice, BigDecimal commissionRatePercent) {
    return calculate(totalPrice, commissionRatePercent, true);
  }

  public static FinanceCalculation calculate(
      BigDecimal totalPrice, BigDecimal commissionRatePercent, boolean wholeVnd) {
    if (totalPrice == null || totalPrice.signum() <= 0) {
      throw new IllegalArgumentException("Total price must be positive");
    }
    if (commissionRatePercent == null) {
      throw new IllegalArgumentException("Commission rate is required");
    }

    BigDecimal normalizedTotal = totalPrice.setScale(2, RoundingMode.HALF_UP);
    BigDecimal normalizedCommissionRate = commissionRatePercent.setScale(2, RoundingMode.HALF_UP);
    BigDecimal commissionRatio =
        commissionRatePercent.divide(BigDecimal.valueOf(100), 8, RoundingMode.HALF_UP);

    BigDecimal commissionAmount =
        normalizedTotal.multiply(commissionRatio).setScale(2, RoundingMode.HALF_UP);
    BigDecimal inspectorNetPayout = normalizedTotal.subtract(commissionAmount);

    // Round the bank transfer once. The commission is the exact remainder.
    if (wholeVnd && normalizedTotal.stripTrailingZeros().scale() <= 0) {
      inspectorNetPayout =
          normalizedTotal
              .multiply(BigDecimal.ONE.subtract(commissionRatio))
              .setScale(0, RoundingMode.HALF_UP)
              .setScale(2);
      commissionAmount = normalizedTotal.subtract(inspectorNetPayout);
    }
    return new FinanceCalculation(
        normalizedTotal, normalizedCommissionRate, commissionAmount, inspectorNetPayout);
  }

  public record FinanceCalculation(
      BigDecimal totalPrice,
      BigDecimal commissionRate,
      BigDecimal commissionAmount,
      BigDecimal inspectorNetPayout) {}
}
