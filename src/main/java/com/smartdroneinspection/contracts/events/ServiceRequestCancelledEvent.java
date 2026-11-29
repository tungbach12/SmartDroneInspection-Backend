package com.smartdroneinspection.contracts.events;

import java.time.Instant;
import java.util.UUID;

/** Published when a Manager cancels an OPEN or QUOTED service request. */
public record ServiceRequestCancelledEvent(
    UUID requestId, UUID ownerCustomerId, String description, String reason, Instant occurredAt) {}
