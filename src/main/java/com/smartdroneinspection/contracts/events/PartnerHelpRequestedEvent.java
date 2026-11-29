package com.smartdroneinspection.contracts.events;

import java.time.Instant;
import java.util.UUID;

/** Published when an assigned inspector posts an explicit "[Need help ...]" escalation message. */
public record PartnerHelpRequestedEvent(
    UUID requestId,
    UUID messageId,
    UUID inspectorId,
    String inspectorName,
    UUID assignedManagerId,
    String requestLabel,
    String rawBody,
    Instant occurredAt) {}
