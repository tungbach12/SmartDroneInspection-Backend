package com.smartdroneinspection.users.api.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record GoogleRegistrationRequest(
    @NotBlank @Size(max = 8192) String idToken,
    @AssertTrue(message = "Accept the Terms & Conditions to create an account.")
        boolean termsAccepted) {}
