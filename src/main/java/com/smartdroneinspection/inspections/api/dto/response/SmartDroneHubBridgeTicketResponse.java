package com.smartdroneinspection.inspections.api.dto.response;

public record SmartDroneHubBridgeTicketResponse(
    String ticket, int expiresInSeconds, String wsPath) {}
