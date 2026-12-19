package com.smartdroneinspection.shared;

import java.time.Instant;

/** Published when an admin updates or resets the global demo clock offset. */
public record DemoClockUpdatedEvent(Instant effectiveNow) {}
