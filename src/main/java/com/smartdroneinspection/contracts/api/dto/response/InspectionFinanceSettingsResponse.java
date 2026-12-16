package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.InspectionFinanceSettings;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record InspectionFinanceSettingsResponse(
    BigDecimal commissionRate,
    BigDecimal depositRate,
    int paymentDueDays,
    boolean configured,
    UUID updatedByUserId,
    Instant updatedAt) {

  public static InspectionFinanceSettingsResponse from(
      InspectionFinanceSettings settings, int defaultPaymentDueDays) {
    return new InspectionFinanceSettingsResponse(
        settings.getCommissionRate(),
        settings.getDepositRate(),
        settings.getPaymentDueDays() != null ? settings.getPaymentDueDays() : defaultPaymentDueDays,
        settings.isFullyConfigured(),
        settings.getUpdatedByUserId(),
        settings.getUpdatedAt());
  }

  public static InspectionFinanceSettingsResponse unconfigured(int defaultPaymentDueDays) {
    return new InspectionFinanceSettingsResponse(
        null,
        InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE,
        defaultPaymentDueDays,
        false,
        null,
        null);
  }
}
