package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.constraints.*;
import java.time.Instant;

public record TransferProofRequest(
    @NotNull Instant transferredAt,
    @NotBlank String mediaType,
    @NotNull @Size(min = 1, max = 5242880) byte[] content,
    @Size(max = 150) String bank,
    @Size(max = 64) String accountNumber,
    @Size(max = 150) String holder) {}
