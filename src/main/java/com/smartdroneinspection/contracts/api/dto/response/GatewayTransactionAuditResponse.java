package com.smartdroneinspection.contracts.api.dto.response;

import java.time.Instant;
import java.util.UUID;

/** Audit log item representing an inbound VNPay or Sepay gateway verification event. */
public record GatewayTransactionAuditResponse(
    UUID id,
    String gateway,
    String externalId,
    Long orderCode,
    Long amount,
    String accountNumber,
    String status,
    String detail,
    Instant receivedAt,
    Instant updatedAt,
    String matchedTargetKind,
    UUID matchedRequestId,
    UUID matchedOccurrenceId) {}
