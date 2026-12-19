package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public record CollectionPlanRequest(
    @NotBlank @Size(max = 500) String plan,
    @NotBlank @Size(max = 100) String owner,
    @NotNull LocalDate nextReview) {}
