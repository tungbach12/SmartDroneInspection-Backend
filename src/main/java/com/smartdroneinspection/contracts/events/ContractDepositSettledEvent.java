package com.smartdroneinspection.contracts.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Published when a service contract's upfront deposit is confirmed (Sepay, VNPay, or Cash). */
public record ContractDepositSettledEvent(
    UUID requestId,
    UUID ownerCustomerId,
    UUID assignedManagerId,
    String description,
    BigDecimal depositAmount,
    BigDecimal depositRate,
    String depositMethod,
    String depositReference,
    Instant occurredAt) {}
