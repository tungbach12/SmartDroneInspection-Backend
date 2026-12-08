package com.smartdroneinspection.users.service;

import com.smartdroneinspection.users.repository.AuthSessionRepository;
import com.smartdroneinspection.users.repository.OtpChallengeRepository;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Periodically prunes expired or revoked auth sessions and expired or consumed OTP challenges so
 * transient authentication tables do not grow unbounded over time.
 */
@Service
@EnableConfigurationProperties(AuthRetentionProperties.class)
public class AuthRetentionCleanupService {

  private static final Logger log = LoggerFactory.getLogger(AuthRetentionCleanupService.class);

  private final AuthSessionRepository sessions;
  private final OtpChallengeRepository challenges;
  private final AuthRetentionProperties properties;

  public AuthRetentionCleanupService(
      AuthSessionRepository sessions,
      OtpChallengeRepository challenges,
      AuthRetentionProperties properties) {
    this.sessions = sessions;
    this.challenges = challenges;
    this.properties = properties;
  }

  public record Summary(int deletedSessions, int deletedChallenges) {}

  @Scheduled(cron = "${app.auth-retention.cleanup-cron:0 30 3 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void cleanupExpiredAuthState() {
    if (!properties.enabled()) {
      log.debug("Auth retention cleanup is disabled; skipping");
      return;
    }
    try {
      Summary summary = runOnce(Instant.now());
      if (summary.deletedSessions() > 0 || summary.deletedChallenges() > 0) {
        log.info(
            "Auth retention cleanup finished: deletedSessions={}, deletedChallenges={}",
            summary.deletedSessions(),
            summary.deletedChallenges());
      }
    } catch (Exception ex) {
      log.warn("Auth retention cleanup failed: {}", ex.getMessage());
    }
  }

  @Transactional
  public Summary runOnce(Instant now) {
    Instant sessionCutoff = now.minus(properties.sessionRetention());
    Instant challengeCutoff = now.minus(properties.otpRetention());
    int deletedSessions = sessions.purgeStaleSessions(sessionCutoff);
    int deletedChallenges = challenges.purgeStaleChallenges(challengeCutoff);
    return new Summary(deletedSessions, deletedChallenges);
  }
}
