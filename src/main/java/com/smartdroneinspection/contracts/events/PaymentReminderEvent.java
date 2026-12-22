package com.smartdroneinspection.contracts.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentReminderEvent(
    UUID occurrenceId,
    UUID requestId,
    int occurrenceIndex,
    UUID inspectionId,
    UUID customerId,
    Instant dueAt,
    BigDecimal balance,
    int daysLeft,
    UUID managerId,
    java.util.Set<String> recipients) {}
