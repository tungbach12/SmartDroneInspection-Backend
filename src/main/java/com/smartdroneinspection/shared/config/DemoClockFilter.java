package com.smartdroneinspection.shared.config;

import com.smartdroneinspection.shared.DemoClock;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Applies {@link DemoClock#HEADER_NAME} for demo/dev requests while leaving authentication,
 * webhooks, and actuator endpoints strictly on real wall-clock time.
 */
public class DemoClockFilter extends OncePerRequestFilter {

  private final boolean enabled;

  public DemoClockFilter(boolean enabled) {
    this.enabled = enabled;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (!enabled) {
      return true;
    }
    String path = request.getRequestURI();
    return path == null
        || path.startsWith("/api/v1/auth/")
        || path.startsWith("/api/v1/mobile/auth/")
        || path.startsWith("/api/v1/webhooks/")
        || path.startsWith("/actuator/")
        || path.equals("/error");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    Optional<Instant> override = DemoClock.parseHeader(request.getHeader(DemoClock.HEADER_NAME));
    try {
      override.ifPresent(DemoClock::setOverride);
      filterChain.doFilter(request, response);
    } finally {
      DemoClock.clear();
    }
  }
}
