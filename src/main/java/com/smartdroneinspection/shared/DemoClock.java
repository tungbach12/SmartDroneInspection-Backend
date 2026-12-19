package com.smartdroneinspection.shared;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Request-scoped mock clock for local/demo testing. Only populated by {@code DemoClockFilter} when
 * {@code app.demo.mock-clock-enabled=true}, and never used for authentication or JWT validation.
 */
public final class DemoClock {

  public static final String HEADER_NAME = "X-Demo-Now";
  public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private static final Instant MIN_ALLOWED = Instant.parse("2000-01-01T00:00:00Z");
  private static final Instant MAX_ALLOWED = Instant.parse("2100-01-01T00:00:00Z");
  private static final ThreadLocal<Instant> OVERRIDE = new ThreadLocal<>();

  private DemoClock() {}

  public static Instant now() {
    Instant override = OVERRIDE.get();
    return override != null ? override : Instant.now();
  }

  public static LocalDate today() {
    Instant override = OVERRIDE.get();
    return override != null ? LocalDate.ofInstant(override, DEFAULT_ZONE) : LocalDate.now();
  }

  public static LocalDate today(ZoneId zone) {
    Instant override = OVERRIDE.get();
    return override != null ? LocalDate.ofInstant(override, zone) : LocalDate.now(zone);
  }

  public static boolean isOverridden() {
    return OVERRIDE.get() != null;
  }

  public static void setOverride(Instant instant) {
    if (instant == null) {
      OVERRIDE.remove();
      return;
    }
    OVERRIDE.set(instant);
  }

  public static void clear() {
    OVERRIDE.remove();
  }

  public static Optional<Instant> parseHeader(String raw) {
    if (raw == null || raw.isBlank()) {
      return Optional.empty();
    }
    try {
      Instant parsed = Instant.parse(raw.trim());
      if (parsed.isBefore(MIN_ALLOWED) || parsed.isAfter(MAX_ALLOWED)) {
        return Optional.empty();
      }
      return Optional.of(parsed);
    } catch (DateTimeParseException ex) {
      return Optional.empty();
    }
  }
}
