package com.smartdroneinspection.inspections.api.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public record UpdateInspectionDispatchRequest(
    @NotNull Instant plannedStartAt,
    @NotNull Instant plannedEndAt,
    UUID inspectorId,
    UUID droneId) {}
