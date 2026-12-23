package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrenceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdminInvoiceResponse(
    UUID requestId,
    UUID id,
    int occurrenceIndex,
    UUID inspectionId,
    OccurrenceStatus status,
    BigDecimal totalPrice,
    BigDecimal depositAllocatedAmount,
    Instant reportAcceptedAt,
    OccurrencePaymentStatus paymentStatus,
    String paymentMethod,
    Instant paymentConfirmedAt,
    BigDecimal refundedAmount) {}
