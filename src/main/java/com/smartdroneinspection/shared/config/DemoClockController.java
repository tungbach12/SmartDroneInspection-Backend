package com.smartdroneinspection.shared.config;

import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.DemoClockUpdatedEvent;
import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.exception.BusinessException;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposes read-only global demo clock status and ADMIN-only global offset controls. */
@RestController
@RequestMapping("/api/v1/demo-clock")
public class DemoClockController {

  private static final Logger log = LoggerFactory.getLogger(DemoClockController.class);

  private final boolean enabled;
  private final ApplicationEventPublisher eventPublisher;

  public DemoClockController(boolean enabled) {
    this(enabled, null);
  }

  @Autowired
  public DemoClockController(
      @Value("${app.demo.mock-clock-enabled:true}") boolean enabled,
      ApplicationEventPublisher eventPublisher) {
    this.enabled = enabled;
    this.eventPublisher = eventPublisher;
    DemoClock.setGlobalEnabled(enabled);
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<DemoClockStatusResponse> status() {
    return ApiResponse.success(buildStatus());
  }

  @PutMapping("/global")
  @PreAuthorize("hasRole('ADMIN')")
  public ApiResponse<DemoClockStatusResponse> updateGlobal(
      @AuthenticationPrincipal Jwt jwt, @RequestBody UpdateGlobalDemoClockRequest request) {
    requireEnabled();
    if (request == null || (request.offsetMs() == null && request.targetNow() == null)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "DEMO_CLOCK_VALUE_REQUIRED",
          "Provide either offsetMs or targetNow.");
    }
    long previousOffsetMs = DemoClock.getGlobalOffsetMs();
    try {
      if (request.targetNow() != null) {
        DemoClock.setGlobalTarget(request.targetNow());
      } else {
        DemoClock.setGlobalOffsetMs(request.offsetMs());
      }
    } catch (IllegalArgumentException ex) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "DEMO_CLOCK_VALUE_INVALID", ex.getMessage());
    }
    DemoClockStatusResponse updated = buildStatus();
    log.info(
        "Global demo clock updated by admin={} previousOffsetMs={} newOffsetMs={} effectiveNow={}",
        jwt != null ? jwt.getSubject() : "unknown",
        previousOffsetMs,
        updated.globalOffsetMs(),
        updated.effectiveNow());
    publishClockUpdated(updated.effectiveNow());
    return ApiResponse.success(updated);
  }

  @DeleteMapping("/global")
  @PreAuthorize("hasRole('ADMIN')")
  public ApiResponse<DemoClockStatusResponse> resetGlobal(@AuthenticationPrincipal Jwt jwt) {
    requireEnabled();
    long previousOffsetMs = DemoClock.getGlobalOffsetMs();
    DemoClock.resetGlobalOffset();
    DemoClockStatusResponse updated = buildStatus();
    log.info(
        "Global demo clock reset to live by admin={} previousOffsetMs={}",
        jwt != null ? jwt.getSubject() : "unknown",
        previousOffsetMs);
    publishClockUpdated(updated.effectiveNow());
    return ApiResponse.success(updated);
  }

  private void publishClockUpdated(Instant effectiveNow) {
    if (eventPublisher == null || effectiveNow == null) {
      return;
    }
    try {
      eventPublisher.publishEvent(new DemoClockUpdatedEvent(effectiveNow));
    } catch (RuntimeException ex) {
      log.warn("Post-update demo clock listener failed: {}", ex.getMessage());
    }
  }

  private void requireEnabled() {
    if (!enabled) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "DEMO_CLOCK_DISABLED", "Demo clock is disabled on this server.");
    }
  }

  private DemoClockStatusResponse buildStatus() {
    long offsetMs = DemoClock.getGlobalOffsetMs();
    boolean overridden = enabled && offsetMs != 0L;
    Instant serverNow = Instant.now();
    Instant effectiveNow = overridden ? serverNow.plusMillis(offsetMs) : serverNow;
    return new DemoClockStatusResponse(enabled, serverNow, effectiveNow, overridden, offsetMs);
  }

  public record UpdateGlobalDemoClockRequest(Long offsetMs, Instant targetNow) {}

  public record DemoClockStatusResponse(
      boolean enabled,
      Instant serverNow,
      Instant effectiveNow,
      boolean overridden,
      long globalOffsetMs) {}
}
