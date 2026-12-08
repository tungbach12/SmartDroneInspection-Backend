package com.smartdroneinspection.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.users.repository.AuthSessionRepository;
import com.smartdroneinspection.users.repository.OtpChallengeRepository;
import com.smartdroneinspection.users.service.AuthRetentionCleanupService;
import com.smartdroneinspection.users.service.AuthRetentionProperties;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AuthRetentionCleanupServiceTest {

  @Test
  void runOncePurgesSessionsAndOtpChallengesUsingConfiguredCutoffs() {
    AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    OtpChallengeRepository challenges = mock(OtpChallengeRepository.class);
    AuthRetentionProperties props =
        new AuthRetentionProperties(Duration.ofDays(30), Duration.ofDays(7), true);
    Instant now = Instant.parse("2026-12-08T03:30:00Z");

    when(sessions.purgeStaleSessions(now.minus(Duration.ofDays(30)))).thenReturn(5);
    when(challenges.purgeStaleChallenges(now.minus(Duration.ofDays(7)))).thenReturn(12);

    AuthRetentionCleanupService service =
        new AuthRetentionCleanupService(sessions, challenges, props);
    var summary = service.runOnce(now);

    assertThat(summary.deletedSessions()).isEqualTo(5);
    assertThat(summary.deletedChallenges()).isEqualTo(12);
    verify(sessions).purgeStaleSessions(now.minus(Duration.ofDays(30)));
    verify(challenges).purgeStaleChallenges(now.minus(Duration.ofDays(7)));
  }

  @Test
  void scheduledCleanupSkipsWhenDisabled() {
    AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    OtpChallengeRepository challenges = mock(OtpChallengeRepository.class);
    AuthRetentionProperties props =
        new AuthRetentionProperties(Duration.ofDays(30), Duration.ofDays(7), false);

    AuthRetentionCleanupService service =
        new AuthRetentionCleanupService(sessions, challenges, props);
    service.cleanupExpiredAuthState();

    verify(sessions, never()).purgeStaleSessions(any());
    verify(challenges, never()).purgeStaleChallenges(any());
  }
}
