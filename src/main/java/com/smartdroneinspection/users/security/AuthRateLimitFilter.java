package com.smartdroneinspection.users.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

  private static final int LIMIT = 10;
  private static final int OTP_LIMIT = 5;
  private static final long WINDOW_SECONDS = 60;
  private static final int MAX_TRACKED_CLIENTS = 10_000;
  private final boolean enabled;
  private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
  private final AtomicInteger requests = new AtomicInteger();

  public AuthRateLimitFilter() {
    this(true);
  }

  AuthRateLimitFilter(boolean enabled) {
    this.enabled = enabled;
  }

  @Autowired
  public AuthRateLimitFilter(Environment environment) {
    this(isEnabledFor(environment));
  }

  static boolean isEnabledFor(Environment environment) {
    if (environment == null) {
      return false;
    }
    Boolean explicit = environment.getProperty("app.auth.rate-limit.enabled", Boolean.class);
    if (explicit != null) {
      return explicit;
    }
    return environment.matchesProfiles("prod", "production");
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (!enabled || !"POST".equals(request.getMethod())) {
      return true;
    }
    String path = request.getRequestURI();
    return !(path.endsWith("/auth/login")
        || path.endsWith("/auth/password/setup")
        || path.endsWith("/auth/otp/send")
        || path.endsWith("/auth/otp/verify")
        || path.endsWith("/auth/google")
        || path.endsWith("/auth/google/register")
        || path.endsWith("/auth/register")
        || path.endsWith("/airspace/evaluate"));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    long now = Instant.now().getEpochSecond();
    String key = request.getRemoteAddr();
    Window window =
        windows.compute(
            key,
            (ignored, existing) -> {
              if (existing == null || existing.startedAt() + WINDOW_SECONDS <= now) {
                return new Window(now, 1);
              }
              return new Window(existing.startedAt(), existing.count() + 1);
            });

    if ((requests.incrementAndGet() & 1023) == 0 || windows.size() > MAX_TRACKED_CLIENTS) {
      windows.entrySet().removeIf(entry -> entry.getValue().startedAt() + WINDOW_SECONDS <= now);
    }

    int limit = request.getRequestURI().contains("/auth/otp/") ? OTP_LIMIT : LIMIT;
    if (window.count() > limit) {
      long retryAfter = Math.max(1, window.startedAt() + WINDOW_SECONDS - now);
      response.setStatus(429);
      response.setHeader("Retry-After", Long.toString(retryAfter));
      response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
      response
          .getWriter()
          .write(
              "{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,\"code\":\"RATE_LIMITED\"}");
      return;
    }
    filterChain.doFilter(request, response);
  }

  private record Window(long startedAt, int count) {}
}
