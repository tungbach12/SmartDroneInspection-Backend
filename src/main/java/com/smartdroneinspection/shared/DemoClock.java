package com.smartdroneinspection.shared;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Global server-side demo clock offset controlled solely by {@code ADMIN} when {@code
 * app.demo.mock-clock-enabled=true}. Used across MF2, MF3, and MF4 business lifecycle, scheduling,
 * and payment-due/overdue demo flows; never used for authentication, JWT, OTP retention, rate
 * limiting, cookies, or signed media tickets.
 */
public final class DemoClock {

  public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private static final long MAX_OFFSET_MS = 20L * 365 * 24 * 60 * 60 * 1000;
  private static final Instant MIN_ALLOWED = Instant.parse("2000-01-01T00:00:00Z");
  private static final Instant MAX_ALLOWED = Instant.parse("2100-01-01T00:00:00Z");
  private static final AtomicBoolean GLOBAL_ENABLED = new AtomicBoolean(true);
  private static final AtomicLong GLOBAL_OFFSET_MS = new AtomicLong(0L);
  private static final ThreadLocal<Instant> TEST_OVERRIDE = new ThreadLocal<>();

  private DemoClock() {}

  public static Instant now() {
    Instant testOverride = TEST_OVERRIDE.get();
    if (testOverride != null) {
      return testOverride;
    }
    if (!GLOBAL_ENABLED.get()) {
      return Instant.now();
    }
    long offsetMs = GLOBAL_OFFSET_MS.get();
    return offsetMs != 0L ? Instant.now().plusMillis(offsetMs) : Instant.now();
  }

  public static LocalDate today() {
    return isOverridden() ? LocalDate.ofInstant(now(), DEFAULT_ZONE) : LocalDate.now();
  }

  public static LocalDate today(ZoneId zone) {
    return isOverridden() ? LocalDate.ofInstant(now(), zone) : LocalDate.now(zone);
  }

  public static boolean isOverridden() {
    return TEST_OVERRIDE.get() != null || (GLOBAL_ENABLED.get() && GLOBAL_OFFSET_MS.get() != 0L);
  }

  public static void setGlobalEnabled(boolean enabled) {
    GLOBAL_ENABLED.set(enabled);
  }

  public static boolean isGlobalEnabled() {
    return GLOBAL_ENABLED.get();
  }

  public static long getGlobalOffsetMs() {
    return GLOBAL_ENABLED.get() ? GLOBAL_OFFSET_MS.get() : 0L;
  }

  public static void setGlobalOffsetMs(long offsetMs) {
    if (Math.abs(offsetMs) > MAX_OFFSET_MS) {
      throw new IllegalArgumentException("Demo clock offset exceeds the allowed ±20 year range.");
    }
    GLOBAL_OFFSET_MS.set(offsetMs);
  }

  public static void setGlobalTarget(Instant targetNow) {
    if (targetNow == null) {
      throw new IllegalArgumentException("Target timestamp is required.");
    }
    if (targetNow.isBefore(MIN_ALLOWED) || targetNow.isAfter(MAX_ALLOWED)) {
      throw new IllegalArgumentException("Target timestamp must be between 2000 and 2100.");
    }
    long offsetMs = Duration.between(Instant.now(), targetNow).toMillis();
    setGlobalOffsetMs(offsetMs);
  }

  public static void resetGlobalOffset() {
    GLOBAL_OFFSET_MS.set(0L);
  }

  public static void setOverride(Instant instant) {
    if (instant == null) {
      TEST_OVERRIDE.remove();
      return;
    }
    TEST_OVERRIDE.set(instant);
  }

  public static void clear() {
    TEST_OVERRIDE.remove();
  }
}
