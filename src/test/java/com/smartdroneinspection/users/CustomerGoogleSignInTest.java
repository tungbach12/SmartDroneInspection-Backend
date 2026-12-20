package com.smartdroneinspection.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.shared.config.AuthProperties;
import com.smartdroneinspection.shared.exception.AuthException;
import com.smartdroneinspection.users.api.dto.response.AuthStep;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.AuthSessionRepository;
import com.smartdroneinspection.users.repository.InspectorProfileRepository;
import com.smartdroneinspection.users.repository.UserRepository;
import com.smartdroneinspection.users.security.AccessTokenService;
import com.smartdroneinspection.users.security.AccessTokenService.IssuedAccessToken;
import com.smartdroneinspection.users.security.AuthSecurityBeans.AuthSecrets;
import com.smartdroneinspection.users.security.GoogleTokenVerifier;
import com.smartdroneinspection.users.security.GoogleTokenVerifier.VerifiedGmail;
import com.smartdroneinspection.users.service.AuthService;
import com.smartdroneinspection.users.service.LoginFailureService;
import com.smartdroneinspection.users.service.LoginOtpService;
import com.smartdroneinspection.users.service.OrganizationRegistrationService;
import com.smartdroneinspection.users.service.PasswordPolicy;
import com.smartdroneinspection.users.service.PilotLicenseClassService;
import com.smartdroneinspection.users.service.SecurityAuditService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class CustomerGoogleSignInTest {

  private static final String EMAIL = "customer@gmail.com";
  private final UserRepository users = mock(UserRepository.class);
  private final AuthSessionRepository sessions = mock(AuthSessionRepository.class);
  private final AccessTokenService tokens = mock(AccessTokenService.class);
  private final GoogleTokenVerifier verifier = mock(GoogleTokenVerifier.class);
  private AuthService auth;

  @BeforeEach
  void setUp() {
    when(verifier.verifyGmail("credential")).thenReturn(new VerifiedGmail(EMAIL, "Customer"));
    auth =
        new AuthService(
            users,
            sessions,
            mock(PasswordEncoder.class),
            mock(PasswordPolicy.class),
            tokens,
            new AuthProperties(),
            new AuthSecrets(new SecretKeySpec(new byte[32], "HmacSHA256"), "test-pepper"),
            mock(LoginFailureService.class),
            mock(SecurityAuditService.class),
            mock(LoginOtpService.class),
            mock(InspectorProfileRepository.class),
            mock(PilotLicenseClassService.class),
            verifier,
            mock(OrganizationRegistrationService.class));
  }

  @Test
  void opensSessionForExistingCustomer() {
    User customer = register(UserRole.CUSTOMER, UserStatus.ACTIVE);
    when(sessions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    when(tokens.issue(eq(customer), any()))
        .thenReturn(new IssuedAccessToken("access-token", Instant.now().plusSeconds(300)));

    var result = auth.loginWithGoogle("credential", "127.0.0.1", "test", "request");

    assertThat(result.response().step()).isEqualTo(AuthStep.AUTHENTICATED);
    assertThat(result.response().user().roles()).containsExactly("CUSTOMER");
    assertThat(result.refreshToken()).isNotBlank();
  }

  @Test
  void rejectsUnknownGmail() {
    assertDenied("GOOGLE_CUSTOMER_ACCOUNT_REQUIRED");
  }

  @ParameterizedTest
  @EnumSource(value = UserRole.class, names = "CUSTOMER", mode = EnumSource.Mode.EXCLUDE)
  void rejectsAccountsForOtherPortals(UserRole role) {
    register(role, UserStatus.ACTIVE);
    assertDenied("GOOGLE_CUSTOMER_ACCOUNT_REQUIRED");
  }

  @Test
  void rejectsSuspendedCustomer() {
    register(UserRole.CUSTOMER, UserStatus.SUSPENDED);
    assertDenied("GOOGLE_CUSTOMER_ACCOUNT_REQUIRED");
  }

  @Test
  void requiresInitialPasswordSetup() {
    register(UserRole.CUSTOMER, UserStatus.ACTIVE).requirePasswordChange();
    assertDenied("GOOGLE_PASSWORD_SETUP_REQUIRED");
  }

  private User register(UserRole role, UserStatus status) {
    User user = new User(EMAIL, "Customer", null, null, "password-hash", status);
    user.addRole(role);
    ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
    when(users.findByNormalizedEmail(EMAIL)).thenReturn(Optional.of(user));
    return user;
  }

  private void assertDenied(String code) {
    assertThatThrownBy(() -> auth.loginWithGoogle("credential", "127.0.0.1", "test", "request"))
        .isInstanceOfSatisfying(
            AuthException.class, error -> assertThat(error.code()).isEqualTo(code));
    verifyNoInteractions(sessions, tokens);
  }
}
