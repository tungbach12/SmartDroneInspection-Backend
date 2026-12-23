package com.smartdroneinspection.contracts.events;

import java.util.UUID;

public record RefundReviewEvent(
    UUID reviewId, UUID recipient, String role, String status, long amount, String note) {}
