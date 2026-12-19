package com.smartdroneinspection.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.DemoClockUpdatedEvent;
import com.smartdroneinspection.shared.config.DemoClockController.UpdateGlobalDemoClockRequest;
import com.smartdroneinspection.shared.exception.BusinessException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;

class DemoClockControllerTest {

  @AfterEach
  void tearDown() {
    DemoClock.clear();
    DemoClock.resetGlobalOffset();
    DemoClock.setGlobalEnabled(true);
  }

  @Test
  void adminUpdatesAndResetsGlobalOffset() {
    DemoClockController controller = new DemoClockController(true);
    long oneDayMs = Duration.ofDays(1).toMillis();

    var updated =
        controller.updateGlobal(null, new UpdateGlobalDemoClockRequest(oneDayMs, null)).data();
    assertThat(updated.enabled()).isTrue();
    assertThat(updated.overridden()).isTrue();
    assertThat(updated.globalOffsetMs()).isEqualTo(oneDayMs);
    assertThat(Duration.between(Instant.now(), DemoClock.now()).toHours()).isBetween(23L, 25L);

    var reset = controller.resetGlobal(null).data();
    assertThat(reset.overridden()).isFalse();
    assertThat(reset.globalOffsetMs()).isZero();
    assertThat(Math.abs(Duration.between(Instant.now(), DemoClock.now()).toSeconds()))
        .isLessThan(5L);
  }

  @Test
  void supportsTargetTimestampAndRejectsOutOfRangeOrEmpty() {
    DemoClockController controller = new DemoClockController(true);
    Instant target = Instant.now().plus(5, ChronoUnit.DAYS);

    var updated =
        controller.updateGlobal(null, new UpdateGlobalDemoClockRequest(null, target)).data();
    assertThat(updated.overridden()).isTrue();
    assertThat(Math.abs(Duration.between(target, DemoClock.now()).toSeconds())).isLessThan(5L);

    assertThatThrownBy(
            () -> controller.updateGlobal(null, new UpdateGlobalDemoClockRequest(null, null)))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).status()).isEqualTo(HttpStatus.BAD_REQUEST));

    assertThatThrownBy(
            () ->
                controller.updateGlobal(
                    null,
                    new UpdateGlobalDemoClockRequest(null, Instant.parse("1999-01-01T00:00:00Z"))))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex ->
                assertThat(((BusinessException) ex).code()).isEqualTo("DEMO_CLOCK_VALUE_INVALID"));
  }

  @Test
  void rejectsUpdatesAndIgnoresGlobalOffsetWhenDisabled() {
    DemoClock.setGlobalOffsetMs(Duration.ofDays(3).toMillis());
    DemoClockController controller = new DemoClockController(false);

    var status = controller.status().data();
    assertThat(status.enabled()).isFalse();
    assertThat(status.overridden()).isFalse();
    assertThat(status.globalOffsetMs()).isZero();
    assertThat(Math.abs(Duration.between(Instant.now(), DemoClock.now()).toSeconds()))
        .isLessThan(5L);

    assertThatThrownBy(
            () ->
                controller.updateGlobal(
                    null, new UpdateGlobalDemoClockRequest(Duration.ofDays(1).toMillis(), null)))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).status()).isEqualTo(HttpStatus.FORBIDDEN));

    assertThatThrownBy(() -> controller.resetGlobal(null))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).code()).isEqualTo("DEMO_CLOCK_DISABLED"));
  }

  @Test
  void publishesDemoClockUpdatedEventOnUpdateAndReset() {
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    DemoClockController controller = new DemoClockController(true, events);
    Instant target = Instant.now().plus(10, ChronoUnit.DAYS);

    controller.updateGlobal(null, new UpdateGlobalDemoClockRequest(null, target));
    controller.resetGlobal(null);

    verify(events, org.mockito.Mockito.times(2)).publishEvent(any(DemoClockUpdatedEvent.class));
  }
}
