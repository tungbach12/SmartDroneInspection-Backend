package com.smartdroneinspection.users.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Retention policy for cleaning up expired/revoked auth sessions and consumed OTP challenges. */
@ConfigurationProperties("app.auth-retention")
public record AuthRetentionProperties(
    @DefaultValue("30d") Duration sessionRetention,
    @DefaultValue("7d") Duration otpRetention,
    @DefaultValue("true") boolean enabled) {

  public AuthRetentionProperties() {
    this(Duration.ofDays(30), Duration.ofDays(7), true);
  }

  public AuthRetentionProperties {
    if (sessionRetention == null || sessionRetention.isNegative() || sessionRetention.isZero()) {
      sessionRetention = Duration.ofDays(30);
    }
    if (otpRetention == null || otpRetention.isNegative() || otpRetention.isZero()) {
      otpRetention = Duration.ofDays(7);
    }
  }
}
