package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

public record RecordInspectorPayoutAdvanceRequest(
    @NotNull UUID reservationId,
    @NotNull @Positive @Digits(integer = 13, fraction = 0) BigDecimal amount,
    @NotBlank @Size(max = 255) String payoutReference,
    @NotBlank @Size(max = 500) String reason) {}
