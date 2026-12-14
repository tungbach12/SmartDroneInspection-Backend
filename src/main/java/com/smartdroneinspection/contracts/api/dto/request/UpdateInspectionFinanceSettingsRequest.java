package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record UpdateInspectionFinanceSettingsRequest(
    @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal commissionRate,
    @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal depositRate,
    @Min(1) @Max(365) @Digits(integer = 3, fraction = 0) BigDecimal paymentDueDays) {

  public UpdateInspectionFinanceSettingsRequest(BigDecimal commissionRate) {
    this(commissionRate, null, null);
  }
}
