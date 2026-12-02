package com.smartdroneinspection.notifications.realtime;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * In-memory store for single-use, short-lived WebSocket handshake tickets so browser clients never
 * place JWT bearer tokens into WebSocket URL query strings.
 */
@Component
public class RealtimeTicketStore {

  static final Duration TICKET_TTL = Duration.ofSeconds(30);
  private static final int CLEANUP_THRESHOLD = 256;

  private record TicketEntry(UUID userId, Instant expiresAt) {}

  private final ConcurrentHashMap<String, TicketEntry> tickets = new ConcurrentHashMap<>();

  public String issue(UUID userId) {
    if (userId == null) {
      throw new IllegalArgumentException("userId must not be null");
    }
    Instant now = Instant.now();
    if (tickets.size() >= CLEANUP_THRESHOLD) {
      pruneExpired(now);
    }
    String token = UUID.randomUUID().toString();
    tickets.put(token, new TicketEntry(userId, now.plus(TICKET_TTL)));
    return token;
  }

  public Optional<UUID> consume(String ticket) {
    if (ticket == null || ticket.isBlank()) {
      return Optional.empty();
    }
    TicketEntry entry = tickets.remove(ticket.trim());
    if (entry == null || entry.expiresAt().isBefore(Instant.now())) {
      return Optional.empty();
    }
    return Optional.of(entry.userId());
  }

  private void pruneExpired(Instant now) {
    tickets.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
  }
}
