package com.smartdroneinspection.infrastructure.dronehub;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Single-use short-lived tickets authorizing a local Inspector bridge to push MAVLink over WSS. */
class TelemetryBridgeTicketStore {

  static final Duration TICKET_TTL = Duration.ofSeconds(120);
  private static final int CLEANUP_THRESHOLD = 256;

  record TicketGrant(UUID actorId, UUID inspectionId, UUID fieldSessionId) {}

  private record TicketEntry(
      UUID actorId, UUID inspectionId, UUID fieldSessionId, Instant expiresAt) {}

  private final ConcurrentHashMap<String, TicketEntry> tickets = new ConcurrentHashMap<>();

  String issue(UUID actorId, UUID inspectionId, UUID fieldSessionId) {
    if (actorId == null || inspectionId == null || fieldSessionId == null) {
      throw new IllegalArgumentException("actorId, inspectionId, and fieldSessionId are required");
    }
    Instant now = Instant.now();
    if (tickets.size() >= CLEANUP_THRESHOLD) {
      pruneExpired(now);
    }
    String token = UUID.randomUUID().toString();
    tickets.put(
        token, new TicketEntry(actorId, inspectionId, fieldSessionId, now.plus(TICKET_TTL)));
    return token;
  }

  Optional<TicketGrant> consume(String ticket) {
    if (ticket == null || ticket.isBlank()) {
      return Optional.empty();
    }
    TicketEntry entry = tickets.remove(ticket.trim());
    if (entry == null || entry.expiresAt().isBefore(Instant.now())) {
      return Optional.empty();
    }
    return Optional.of(
        new TicketGrant(entry.actorId(), entry.inspectionId(), entry.fieldSessionId()));
  }

  private void pruneExpired(Instant now) {
    tickets.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
  }
}
