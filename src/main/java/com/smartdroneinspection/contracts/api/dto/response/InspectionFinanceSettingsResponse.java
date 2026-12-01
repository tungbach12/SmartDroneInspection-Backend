package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.InspectionFinanceSettings;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record InspectionFinanceSettingsResponse(
    BigDecimal commissionRate,
    BigDecimal depositRate,
    boolean configured,
    UUID updatedByUserId,
    Instant updatedAt) {

  public static InspectionFinanceSettingsResponse from(InspectionFinanceSettings settings) {
    return new InspectionFinanceSettingsResponse(
        settings.getCommissionRate(),
        settings.getDepositRate(),
        settings.isFullyConfigured(),
        settings.getUpdatedByUserId(),
        settings.getUpdatedAt());
  }

  public static InspectionFinanceSettingsResponse unconfigured() {
    return new InspectionFinanceSettingsResponse(
        null, InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE, false, null, null);
  }
}
