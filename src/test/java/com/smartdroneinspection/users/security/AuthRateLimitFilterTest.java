package com.smartdroneinspection.users.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthRateLimitFilterTest {

  @Test
  void limitsLoginRequestsPerClientIp() throws ServletException, IOException {
    AuthRateLimitFilter filter = new AuthRateLimitFilter();
    AtomicInteger continued = new AtomicInteger();

    for (int index = 0; index < 11; index++) {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
      request.setRemoteAddr("198.51.100.42");
      MockHttpServletResponse response = new MockHttpServletResponse();
      filter.doFilter(request, response, (req, res) -> continued.incrementAndGet());
      if (index == 10) {
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isNotNull();
      }
    }

    assertThat(continued).hasValue(10);
  }

  @Test
  void skipsRateLimitingOutsideProductionProfilesByDefault() throws ServletException, IOException {
    MockEnvironment devEnv = new MockEnvironment();
    devEnv.setActiveProfiles("dev");
    AuthRateLimitFilter filter = new AuthRateLimitFilter(devEnv);
    AtomicInteger continued = new AtomicInteger();

    for (int index = 0; index < 15; index++) {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
      request.setRemoteAddr("198.51.100.42");
      MockHttpServletResponse response = new MockHttpServletResponse();
      filter.doFilter(request, response, (req, res) -> continued.incrementAndGet());
      assertThat(response.getStatus()).isEqualTo(200);
    }

    assertThat(continued).hasValue(15);
  }

  @Test
  void enablesRateLimitingInProductionProfileAndRespectsExplicitOverride()
      throws ServletException, IOException {
    MockEnvironment prodEnv = new MockEnvironment();
    prodEnv.setActiveProfiles("prod");
    AuthRateLimitFilter prodFilter = new AuthRateLimitFilter(prodEnv);
    AtomicInteger prodContinued = new AtomicInteger();

    for (int index = 0; index < 11; index++) {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
      request.setRemoteAddr("198.51.100.99");
      MockHttpServletResponse response = new MockHttpServletResponse();
      prodFilter.doFilter(request, response, (req, res) -> prodContinued.incrementAndGet());
      if (index == 10) {
        assertThat(response.getStatus()).isEqualTo(429);
      }
    }
    assertThat(prodContinued).hasValue(10);

    MockEnvironment prodDisabledEnv = new MockEnvironment();
    prodDisabledEnv.setActiveProfiles("prod");
    prodDisabledEnv.setProperty("app.auth.rate-limit.enabled", "false");
    AuthRateLimitFilter overrideFilter = new AuthRateLimitFilter(prodDisabledEnv);
    AtomicInteger overrideContinued = new AtomicInteger();

    for (int index = 0; index < 12; index++) {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
      request.setRemoteAddr("198.51.100.99");
      MockHttpServletResponse response = new MockHttpServletResponse();
      overrideFilter.doFilter(request, response, (req, res) -> overrideContinued.incrementAndGet());
      assertThat(response.getStatus()).isEqualTo(200);
    }
    assertThat(overrideContinued).hasValue(12);
  }
}
