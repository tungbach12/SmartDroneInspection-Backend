package com.smartdroneinspection.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.shared.DemoClock;
import jakarta.servlet.FilterChain;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class DemoClockFilterTest {

  @AfterEach
  void tearDown() {
    DemoClock.clear();
  }

  @Test
  void ignoresHeaderWhenDisabled() throws Exception {
    DemoClockFilter filter = new DemoClockFilter(false);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/inspections");
    request.addHeader(DemoClock.HEADER_NAME, "2026-12-25T10:00:00Z");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<Boolean> overridden = new AtomicReference<>(false);

    FilterChain chain = (req, res) -> overridden.set(DemoClock.isOverridden());
    filter.doFilter(request, response, chain);

    assertThat(overridden.get()).isFalse();
    assertThat(DemoClock.isOverridden()).isFalse();
  }

  @Test
  void appliesHeaderForApiRequestsAndClearsAfterwardWhenEnabled() throws Exception {
    DemoClockFilter filter = new DemoClockFilter(true);
    Instant target = Instant.parse("2026-12-25T10:00:00Z");
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/inspections");
    request.addHeader(DemoClock.HEADER_NAME, target.toString());
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<Instant> observed = new AtomicReference<>();

    FilterChain chain = (req, res) -> observed.set(DemoClock.now());
    filter.doFilter(request, response, chain);

    assertThat(observed.get()).isEqualTo(target);
    assertThat(DemoClock.isOverridden()).isFalse();
  }

  @Test
  void skipsAuthAndWebhookPathsEvenWhenEnabled() throws Exception {
    DemoClockFilter filter = new DemoClockFilter(true);
    for (String path :
        new String[] {
          "/api/v1/auth/login",
          "/api/v1/mobile/auth/refresh",
          "/api/v1/webhooks/vnpay/return",
          "/actuator/health"
        }) {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
      request.addHeader(DemoClock.HEADER_NAME, "2026-12-25T10:00:00Z");
      MockHttpServletResponse response = new MockHttpServletResponse();
      AtomicReference<Boolean> overridden = new AtomicReference<>(false);

      filter.doFilter(request, response, (req, res) -> overridden.set(DemoClock.isOverridden()));

      assertThat(overridden.get()).as("path %s must stay on real clock", path).isFalse();
    }
  }

  @Test
  void ignoresInvalidAndOutOfRangeHeaders() {
    assertThat(DemoClock.parseHeader("not-an-instant")).isEmpty();
    assertThat(DemoClock.parseHeader("1999-12-31T23:59:59Z")).isEmpty();
    assertThat(DemoClock.parseHeader("2100-01-01T00:00:01Z")).isEmpty();
    assertThat(DemoClock.parseHeader("2026-12-25T10:00:00Z"))
        .contains(Instant.parse("2026-12-25T10:00:00Z"));
  }
}
