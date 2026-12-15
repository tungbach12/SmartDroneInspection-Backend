package com.smartdroneinspection.inspections.api.dto.response;

import java.util.List;

public record FlightPermitExtractionResponse(
    String permitNumber,
    String issuingAuthority,
    String validFrom,
    String validTo,
    boolean visionEnabled,
    String source,
    List<String> extractedFields,
    List<String> notices) {}
