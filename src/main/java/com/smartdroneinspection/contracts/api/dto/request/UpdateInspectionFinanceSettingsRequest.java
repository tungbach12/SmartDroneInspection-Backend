package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record UpdateInspectionFinanceSettingsRequest(
    @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal commissionRate,
    @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal vatRate,
    @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal tncnRate,
    @DecimalMin("0.00") BigDecimal tncnThresholdAmount,
    @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal depositRate) {

  public UpdateInspectionFinanceSettingsRequest(
      BigDecimal commissionRate,
      BigDecimal vatRate,
      BigDecimal tncnRate,
      BigDecimal tncnThresholdAmount) {
    this(commissionRate, vatRate, tncnRate, tncnThresholdAmount, null);
  }
}
