package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CompleteOccurrenceRefundRequest(
    @NotNull @DecimalMin("0.00") BigDecimal inspectorPayoutReduction,
    @NotNull @DecimalMin("0.00") BigDecimal platformCommissionAdjustment,
    @NotNull @DecimalMin("0.00") BigDecimal platformAbsorbedAmount,
    @NotBlank @Size(max = 255) String externalReference,
    @NotNull @jakarta.validation.Valid TransferProofRequest proof) {
  public CompleteOccurrenceRefundRequest(
      BigDecimal reduction, BigDecimal commission, BigDecimal cost, String ref) {
    this(reduction, commission, cost, ref, null);
  }
}
