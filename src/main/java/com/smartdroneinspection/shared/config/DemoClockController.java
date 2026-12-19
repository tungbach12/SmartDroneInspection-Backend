package com.smartdroneinspection.shared.config;

import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.api.ApiResponse;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposes whether the dev/demo mock clock header is active for this backend instance. */
@RestController
@RequestMapping("/api/v1/demo-clock")
public class DemoClockController {

  private final boolean enabled;

  public DemoClockController(@Value("${app.demo.mock-clock-enabled:true}") boolean enabled) {
    this.enabled = enabled;
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<DemoClockStatusResponse> status() {
    return ApiResponse.success(
        new DemoClockStatusResponse(
            enabled, Instant.now(), DemoClock.now(), enabled && DemoClock.isOverridden()));
  }

  public record DemoClockStatusResponse(
      boolean enabled, Instant serverNow, Instant effectiveNow, boolean overridden) {}
}
