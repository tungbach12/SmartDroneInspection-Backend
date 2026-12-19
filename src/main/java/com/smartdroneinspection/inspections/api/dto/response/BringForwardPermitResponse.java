package com.smartdroneinspection.inspections.api.dto.response;

import java.time.Instant;
import java.util.UUID;

/** Updated timestamps after bringing a future approved permit start forward to now. */
public record BringForwardPermitResponse(
    UUID inspectionId,
    UUID sessionId,
    Instant flightPermitValidFrom,
    Instant plannedStartAt,
    Instant plannedEndAt) {}
