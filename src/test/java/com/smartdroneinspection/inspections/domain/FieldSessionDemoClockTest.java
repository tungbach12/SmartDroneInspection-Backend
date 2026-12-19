package com.smartdroneinspection.inspections.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.shared.DemoClock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class FieldSessionDemoClockTest {

  @AfterEach
  void clearClock() {
    DemoClock.clear();
  }

  @Test
  void completeAndAbortFollowDemoClockAndPopulateSessionDateFromDemoToday() {
    Instant startAt = Instant.parse("2026-12-24T08:45:15Z");
    Instant endAt = Instant.parse("2026-12-24T08:46:35Z");
    DemoClock.setOverride(startAt);

    FieldSession session = FieldSession.opening(UUID.randomUUID());
    session.recordPreFlightDetails(null, List.of(), null);
    session.start(startAt);

    assertThat(session.getSessionDate())
        .isEqualTo(LocalDate.ofInstant(startAt, DemoClock.DEFAULT_ZONE));

    DemoClock.setOverride(endAt);
    session.complete("All items surveyed");

    assertThat(session.getStatus()).isEqualTo(FieldSession.FIELD_COMPLETED);
    assertThat(session.getEndedAt()).isEqualTo(endAt);

    DemoClock.setOverride(startAt);
    FieldSession abortedSession = FieldSession.opening(UUID.randomUUID());
    abortedSession.start(startAt);
    DemoClock.setOverride(endAt);
    abortedSession.abort("Weather shift", UUID.randomUUID());

    assertThat(abortedSession.getStatus()).isEqualTo(FieldSession.ABORTED);
    assertThat(abortedSession.getEndedAt()).isEqualTo(endAt);
  }

  @Test
  void completeAndAbortClampEndedAtToStartedAtWhenClockMovesBackward() {
    Instant futureStart = Instant.parse("2026-12-24T08:45:15Z");
    Instant earlierNow = Instant.parse("2026-12-19T08:46:35Z");

    FieldSession completed = FieldSession.opening(UUID.randomUUID());
    completed.start(futureStart);
    completed.complete("Completed after clock reset", earlierNow);

    assertThat(completed.getEndedAt()).isEqualTo(futureStart);
    assertThat(completed.getUpdatedAt()).isEqualTo(futureStart);

    FieldSession aborted = FieldSession.opening(UUID.randomUUID());
    aborted.start(futureStart);
    aborted.abort("Aborted after clock reset", UUID.randomUUID(), earlierNow);

    assertThat(aborted.getEndedAt()).isEqualTo(futureStart);
    assertThat(aborted.getUpdatedAt()).isEqualTo(futureStart);
  }

  @Test
  void flightFallbackDateFollowsDemoClock() {
    Instant demoInstant = Instant.parse("2026-12-24T08:45:15Z");
    DemoClock.setOverride(demoInstant);

    FieldSessionFlight flight =
        new FieldSessionFlight(UUID.randomUUID(), UUID.randomUUID(), 1, null, null);

    assertThat(flight.getFlightDate())
        .isEqualTo(LocalDate.ofInstant(demoInstant, DemoClock.DEFAULT_ZONE));
    assertThat(flight.getCreatedAt()).isEqualTo(demoInstant);
  }
}
