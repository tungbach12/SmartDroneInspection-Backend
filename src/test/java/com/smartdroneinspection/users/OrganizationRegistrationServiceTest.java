package com.smartdroneinspection.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.shared.api.CustomerAirspaceEvaluation;
import com.smartdroneinspection.shared.api.CustomerAirspacePolicy;
import com.smartdroneinspection.shared.api.CustomerAirspaceStatus;
import com.smartdroneinspection.shared.api.CustomerRegistrationEvent;
import com.smartdroneinspection.shared.exception.AuthException;
import com.smartdroneinspection.users.api.dto.request.FirstAssetRegistrationRequest;
import com.smartdroneinspection.users.api.dto.request.OrganizationRegistrationRequest;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.LoginOtpChannel;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.OtpChallengeRepository;
import com.smartdroneinspection.users.repository.UserRepository;
import com.smartdroneinspection.users.service.LoginOtpDelivery;
import com.smartdroneinspection.users.service.LoginOtpProperties;
import com.smartdroneinspection.users.service.OrganizationRegistrationService;
import com.smartdroneinspection.users.service.PasswordPolicy;
import com.smartdroneinspection.users.service.RegistrationOtpService;
import com.smartdroneinspection.users.service.SecurityAuditService;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class OrganizationRegistrationServiceTest {

  private UserRepository users;
  private ApplicationEventPublisher events;
  private CustomerAirspacePolicy airspace;
  private PasswordEncoder passwords;
  private SecurityAuditService audit;
  private RegistrationOtpService registrationOtp;
  private OrganizationRegistrationService service;

  private final UUID categoryId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    users = mock(UserRepository.class);
    events = mock(ApplicationEventPublisher.class);
    airspace = mock(CustomerAirspacePolicy.class);
    passwords = mock(PasswordEncoder.class);
    audit = mock(SecurityAuditService.class);
    registrationOtp = mock(RegistrationOtpService.class);

    when(passwords.encode(any())).thenReturn("hashed-password");
    when(registrationOtp.isReady()).thenReturn(false);

    service =
        new OrganizationRegistrationService(
            users, events, airspace, passwords, new PasswordPolicy(), audit, registrationOtp);
  }

  @Test
  void restrictedZoneActivatesCustomerImmediatelyWithWarning() {
    String email = "prospect@company.test";
    UUID userId = UUID.randomUUID();

    when(users.findByNormalizedEmail(email)).thenReturn(Optional.empty());
    when(airspace.evaluateCustomerOnboarding(BigDecimal.valueOf(10.95), BigDecimal.valueOf(106.75)))
        .thenReturn(
            new CustomerAirspaceEvaluation(
                CustomerAirspaceStatus.RESTRICTED_ZONE, "Restricted airspace advisory warning"));
    when(users.saveAndFlush(any(User.class)))
        .thenAnswer(
            inv -> {
              User saved = inv.getArgument(0);
              ReflectionTestUtils.setField(saved, "id", userId);
              return saved;
            });

    OrganizationRegistrationRequest request =
        new OrganizationRegistrationRequest(
            email,
            "Corrected Name",
            "New Org",
            "NEW_ORG",
            "ValidPassw0rd!2026",
            new FirstAssetRegistrationRequest(
                "NEW-01",
                "Corrected Bridge",
                "Desc",
                categoryId,
                "District 2",
                BigDecimal.valueOf(10.95),
                BigDecimal.valueOf(106.75),
                null,
                null,
                null));

    var response = service.register(request, "127.0.0.1", "agent", "corr-1");

    assertThat(response.registrationStatus()).isEqualTo("ACTIVE");
    assertThat(response.airspaceClassification()).isEqualTo("RESTRICTED_ZONE");
    assertThat(response.reviewMessage()).contains("Restricted airspace advisory warning");
    assertThat(response.user().roles()).containsExactly("CUSTOMER");
    verify(events).publishEvent(any(CustomerRegistrationEvent.class));
    verify(audit)
        .record(
            eq(null),
            eq(userId),
            eq("ORGANIZATION_REGISTRATION"),
            eq("SUCCESS"),
            any(),
            any(),
            any());
  }

  @Test
  void clearZoneActivatesCustomerImmediately() {
    String email = "clear@company.test";
    UUID userId = UUID.randomUUID();

    when(users.findByNormalizedEmail(email)).thenReturn(Optional.empty());
    when(airspace.evaluateCustomerOnboarding(BigDecimal.valueOf(10.55), BigDecimal.valueOf(106.85)))
        .thenReturn(new CustomerAirspaceEvaluation(CustomerAirspaceStatus.CLEAR_ZONE, "Clear"));
    when(users.saveAndFlush(any(User.class)))
        .thenAnswer(
            inv -> {
              User saved = inv.getArgument(0);
              ReflectionTestUtils.setField(saved, "id", userId);
              return saved;
            });

    OrganizationRegistrationRequest request =
        new OrganizationRegistrationRequest(
            email,
            "Clear Admin",
            "Clear Infrastructure",
            "CLEAR_ORG",
            "ValidPassw0rd!2026",
            new FirstAssetRegistrationRequest(
                "AST-01",
                "Clear Bridge",
                null,
                categoryId,
                "Zone A",
                BigDecimal.valueOf(10.55),
                BigDecimal.valueOf(106.85),
                null,
                null,
                null));

    var response = service.register(request, "127.0.0.1", "agent", "corr-2");

    assertThat(response.registrationStatus()).isEqualTo("ACTIVE");
    assertThat(response.airspaceClassification()).isEqualTo("CLEAR_ZONE");
    assertThat(response.user().roles()).containsExactly("CUSTOMER");
    verify(events).publishEvent(any(CustomerRegistrationEvent.class));
  }

  @Test
  void existingUserRejectsDuplicateEmail() {
    String existingEmail = "existing@company.test";
    UUID existingUserId = UUID.randomUUID();
    User existingUser =
        new User(existingEmail, "Existing Name", null, null, "hash", UserStatus.ACTIVE);
    existingUser.addRole(UserRole.CUSTOMER);
    ReflectionTestUtils.setField(existingUser, "id", existingUserId);

    when(users.findByNormalizedEmail(existingEmail)).thenReturn(Optional.of(existingUser));
    when(airspace.evaluateCustomerOnboarding(any(), any()))
        .thenReturn(new CustomerAirspaceEvaluation(CustomerAirspaceStatus.CLEAR_ZONE, "Clear"));

    OrganizationRegistrationRequest req =
        new OrganizationRegistrationRequest(
            " Existing@Company.test ",
            "Name",
            "Org",
            "ORG_CODE",
            "ValidPassw0rd!2026",
            new FirstAssetRegistrationRequest(
                "A-1",
                "Bridge",
                null,
                categoryId,
                "Loc",
                BigDecimal.valueOf(10.55),
                BigDecimal.valueOf(106.85),
                null,
                null,
                null));

    assertThatThrownBy(() -> service.register(req, "127.0.0.1", "agent", "corr-3"))
        .isInstanceOfSatisfying(
            AuthException.class,
            error -> {
              assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(error.code()).isEqualTo("EMAIL_ALREADY_EXISTS");
            });
    verifyNoInteractions(events, audit, registrationOtp);
  }

  @Test
  void registrationReturnsDuplicateEmailWhenAnotherRequestRegistersItFirst() {
    when(users.saveAndFlush(any()))
        .thenThrow(
            new DataIntegrityViolationException(
                "Duplicate key",
                new ConstraintViolationException(
                    "Duplicate normalized email",
                    new SQLException(),
                    "uq_users_normalized_email")));
    var request =
        new OrganizationRegistrationRequest(
            "concurrent@company.test",
            "Customer",
            "Organization",
            "ORG_CODE",
            "ValidPassw0rd!2026",
            null);

    assertThatThrownBy(() -> service.register(request, "127.0.0.1", "agent", "corr-concurrent"))
        .isInstanceOfSatisfying(
            AuthException.class,
            error -> {
              assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(error.code()).isEqualTo("EMAIL_ALREADY_EXISTS");
            });
    verifyNoInteractions(events, audit);
  }

  @Test
  void registrationOtpIssuesForFreshEmailAndBlocksExistingEmail() {
    OtpChallengeRepository challenges = mock(OtpChallengeRepository.class);
    LoginOtpProperties props = new LoginOtpProperties();
    props.setEnabled(true);
    props.setSmtpHost("smtp.test");
    props.setEmailFrom("noreply@test.local");
    props.setChallengePepper("test-pepper");
    LoginOtpDelivery delivery = mock(LoginOtpDelivery.class);

    RegistrationOtpService otpService =
        new RegistrationOtpService(challenges, users, props, delivery);

    String freshEmail = "fresh@company.test";
    when(users.findByNormalizedEmail(freshEmail)).thenReturn(Optional.empty());
    when(challenges.countByPurposeAndDestinationAndCreatedAtAfter(any(), any(), any()))
        .thenReturn(0L);
    when(challenges.save(any())).thenAnswer(inv -> inv.getArgument(0));

    var otpResult = otpService.send(freshEmail, LoginOtpChannel.EMAIL, "127.0.0.1");
    assertThat(otpResult.challengeToken()).isNotBlank();
    verify(delivery).deliver(eq(LoginOtpChannel.EMAIL), eq(freshEmail), any());
    clearInvocations(delivery, challenges);

    String activeEmail = "active@company.test";
    User activeUser = new User(activeEmail, "Active", null, null, "hash", UserStatus.ACTIVE);
    activeUser.addRole(UserRole.CUSTOMER);
    when(users.findByNormalizedEmail(activeEmail)).thenReturn(Optional.of(activeUser));

    assertThatThrownBy(
            () -> otpService.send(" Active@Company.test ", LoginOtpChannel.EMAIL, "127.0.0.1"))
        .isInstanceOfSatisfying(
            AuthException.class,
            error -> {
              assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(error.code()).isEqualTo("EMAIL_ALREADY_EXISTS");
            });
    verifyNoInteractions(delivery, challenges);
  }
}
