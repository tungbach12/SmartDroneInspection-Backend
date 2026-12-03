package com.smartdroneinspection.users.service;

import com.smartdroneinspection.shared.config.AuthProperties;
import com.smartdroneinspection.shared.exception.AuthException;
import com.smartdroneinspection.users.api.dto.response.AuthFlowResponse;
import com.smartdroneinspection.users.api.dto.response.AuthStep;
import com.smartdroneinspection.users.api.dto.response.UserResponse;
import com.smartdroneinspection.users.domain.AuthSession;
import com.smartdroneinspection.users.domain.InspectorProfile;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.ClientType;
import com.smartdroneinspection.users.events.PilotLicenseUpdatedEvent;
import com.smartdroneinspection.users.events.UserSecurityAlertEvent;
import com.smartdroneinspection.users.repository.AuthSessionRepository;
import com.smartdroneinspection.users.repository.InspectorProfileRepository;
import com.smartdroneinspection.users.repository.UserRepository;
import com.smartdroneinspection.users.security.AccessTokenService;
import com.smartdroneinspection.users.security.AuthCrypto;
import com.smartdroneinspection.users.security.AuthSecurityBeans.AuthSecrets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  private final UserRepository users;
  private final AuthSessionRepository sessions;
  private final PasswordEncoder passwords;
  private final PasswordPolicy passwordPolicy;
  private final AccessTokenService accessTokens;
  private final AuthProperties properties;
  private final String tokenPepper;
  private final LoginFailureService loginFailures;
  private final SecurityAuditService audit;
  private final LoginOtpService loginOtp;
  private final InspectorProfileRepository inspectorProfiles;
  private final PilotLicenseClassService pilotLicenseClassService;
  private final com.smartdroneinspection.users.security.GoogleTokenVerifier googleVerifier;
  private final String dummyPasswordHash;
  private ApplicationEventPublisher eventPublisher;

  @Autowired(required = false)
  public void setEventPublisher(ApplicationEventPublisher eventPublisher) {
    this.eventPublisher = eventPublisher;
  }

  public AuthService(
      UserRepository users,
      AuthSessionRepository sessions,
      PasswordEncoder passwords,
      PasswordPolicy passwordPolicy,
      AccessTokenService accessTokens,
      AuthProperties properties,
      AuthSecrets secrets,
      LoginFailureService loginFailures,
      SecurityAuditService audit,
      LoginOtpService loginOtp,
      InspectorProfileRepository inspectorProfiles,
      PilotLicenseClassService pilotLicenseClassService,
      com.smartdroneinspection.users.security.GoogleTokenVerifier googleVerifier) {
    this.users = users;
    this.sessions = sessions;
    this.passwords = passwords;
    this.passwordPolicy = passwordPolicy;
    this.accessTokens = accessTokens;
    this.properties = properties;
    this.tokenPepper = secrets.refreshTokenPepper();
    this.loginFailures = loginFailures;
    this.audit = audit;
    this.loginOtp = loginOtp;
    this.inspectorProfiles = inspectorProfiles;
    this.pilotLicenseClassService = pilotLicenseClassService;
    this.googleVerifier = googleVerifier;
    this.dummyPasswordHash = passwords.encode(AuthCrypto.randomToken());
  }

  @Transactional(noRollbackFor = AuthException.class)
  public AuthResult login(
      String email,
      String password,
      ClientType clientType,
      String ipAddress,
      String userAgent,
      String correlationId) {
    User user = users.findByNormalizedEmail(User.normalizeEmail(email)).orElse(null);
    if (user == null) {
      passwords.matches(password, dummyPasswordHash);
      audit.record(null, null, "AUTH_LOGIN", "FAILURE", ipAddress, userAgent, correlationId);
      throw AuthException.invalidCredentials();
    }

    if (!user.active() || user.getPasswordHash() == null) {
      audit.record(null, user.getId(), "AUTH_LOGIN", "DENIED", ipAddress, userAgent, correlationId);
      throw AuthException.invalidCredentials();
    }

    if (!passwords.matches(password, user.getPasswordHash())) {
      loginFailures.record(user.getId());
      audit.record(
          null, user.getId(), "AUTH_LOGIN", "FAILURE", ipAddress, userAgent, correlationId);
      throw AuthException.invalidCredentials();
    }

    if (user.isMustChangePassword()) {
      audit.record(
          user.getId(),
          user.getId(),
          "AUTH_LOGIN_PASSWORD_CHANGE_REQUIRED",
          "SUCCESS",
          ipAddress,
          userAgent,
          correlationId);
      return new AuthResult(
          new AuthFlowResponse(AuthStep.PASSWORD_CHANGE_REQUIRED, null, null, 0, toResponse(user)),
          null);
    }

    if (clientType == ClientType.WEB
        && user.roleValues().contains(com.smartdroneinspection.shared.auth.Roles.INSPECTOR)
        && !user.isOtpVerified()) {
      if (!loginOtp.isReady()) {
        throw new AuthException(
            HttpStatus.SERVICE_UNAVAILABLE,
            "OTP_NOT_CONFIGURED",
            "Inspector web verification is not configured.");
      }
      if (passwords.upgradeEncoding(user.getPasswordHash())) {
        user.setPasswordHash(passwords.encode(password));
      }
      audit.record(
          user.getId(),
          user.getId(),
          "AUTH_LOGIN_OTP_REQUIRED",
          "SUCCESS",
          ipAddress,
          userAgent,
          correlationId);
      return new AuthResult(loginOtp.createChallenge(user, ipAddress), null);
    }

    if (passwords.upgradeEncoding(user.getPasswordHash())) {
      user.setPasswordHash(passwords.encode(password));
    }
    user.recordSuccessfulLogin(ipAddress);
    AuthResult result = createSession(user, clientType);
    audit.record(
        user.getId(), user.getId(), "AUTH_LOGIN", "SUCCESS", ipAddress, userAgent, correlationId);
    return result;
  }

  @Transactional(noRollbackFor = AuthException.class)
  public AuthResult loginWithGoogle(
      String idToken,
      ClientType clientType,
      String ipAddress,
      String userAgent,
      String correlationId) {
    com.smartdroneinspection.users.security.GoogleTokenVerifier.GoogleUser googleUser =
        googleVerifier.verify(idToken);
    String email = User.normalizeEmail(googleUser.email());
    User user = users.findByNormalizedEmail(email).orElse(null);

    if (user == null) {
      audit.record(
          null,
          null,
          "AUTH_GOOGLE_LOGIN",
          "DENIED_UNREGISTERED",
          ipAddress,
          userAgent,
          correlationId);
      throw new AuthException(
          HttpStatus.FORBIDDEN,
          "GOOGLE_ACCOUNT_NOT_PROVISIONED",
          "Tài khoản Google ("
              + googleUser.email()
              + ") chưa được Manager cấp quyền truy cập hệ thống. Vui lòng liên hệ quản lý.");
    }

    if (!user.active()) {
      audit.record(
          null,
          user.getId(),
          "AUTH_GOOGLE_LOGIN",
          "DENIED_INACTIVE",
          ipAddress,
          userAgent,
          correlationId);
      throw AuthException.invalidCredentials();
    }

    if (clientType == ClientType.WEB
        && user.roleValues().contains(com.smartdroneinspection.shared.auth.Roles.INSPECTOR)
        && !user.isOtpVerified()) {
      if (!loginOtp.isReady()) {
        throw new AuthException(
            HttpStatus.SERVICE_UNAVAILABLE,
            "OTP_NOT_CONFIGURED",
            "Inspector web verification is not configured.");
      }
      audit.record(
          user.getId(),
          user.getId(),
          "AUTH_GOOGLE_LOGIN_OTP_REQUIRED",
          "SUCCESS",
          ipAddress,
          userAgent,
          correlationId);
      return new AuthResult(loginOtp.createChallenge(user, ipAddress), null);
    }

    user.recordSuccessfulLogin(ipAddress);
    AuthResult result = createSession(user, clientType);
    audit.record(
        user.getId(),
        user.getId(),
        "AUTH_GOOGLE_LOGIN",
        "SUCCESS",
        ipAddress,
        userAgent,
        correlationId);
    return result;
  }

  @Transactional
  public AuthResult processOAuthLogin(
      String email,
      String fullName,
      String avatarUrl,
      ClientType clientType,
      String ipAddress,
      String userAgent,
      String correlationId) {
    if (email == null || email.isBlank()) {
      throw new AuthException(
          HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "Email is required from OAuth provider");
    }
    String normalized = User.normalizeEmail(email);
    User user = users.findByNormalizedEmail(normalized).orElse(null);

    if (user != null) {
      if (!user.active()) {
        audit.record(
            null, user.getId(), "AUTH_OAUTH_LOGIN", "DENIED", ipAddress, userAgent, correlationId);
        throw new AuthException(
            HttpStatus.FORBIDDEN, "ACCOUNT_INACTIVE", "Account is inactive or locked.");
      }
      if ((user.getAvatarUrl() == null || user.getAvatarUrl().isBlank())
          && avatarUrl != null
          && !avatarUrl.isBlank()) {
        user.setAvatarUrl(avatarUrl);
      }
      user.recordSuccessfulLogin(ipAddress);
      users.save(user);
      AuthResult result = createSession(user, clientType);
      audit.record(
          user.getId(),
          user.getId(),
          "AUTH_OAUTH_LOGIN",
          "SUCCESS",
          ipAddress,
          userAgent,
          correlationId);
      return result;
    }

    // Auto-create user with CUSTOMER role if not existing
    String name = (fullName != null && !fullName.isBlank()) ? fullName.trim() : email.split("@")[0];
    User newUser =
        new User(
            email.trim(),
            name,
            null,
            avatarUrl,
            null,
            com.smartdroneinspection.users.domain.enums.UserStatus.ACTIVE);
    newUser.addRole(com.smartdroneinspection.users.domain.enums.UserRole.CUSTOMER);
    newUser.recordSuccessfulLogin(ipAddress);
    User saved = users.save(newUser);
    AuthResult result = createSession(saved, clientType);
    audit.record(
        saved.getId(),
        saved.getId(),
        "AUTH_OAUTH_REGISTER",
        "SUCCESS",
        ipAddress,
        userAgent,
        correlationId);
    return result;
  }

  @Transactional
  public AuthResult changeInitialPassword(
      String email,
      String currentPassword,
      String newPassword,
      ClientType clientType,
      String ipAddress,
      String userAgent,
      String correlationId) {
    User user =
        users
            .findByNormalizedEmail(User.normalizeEmail(email))
            .orElseThrow(AuthException::invalidCredentials);
    if (!user.active()
        || !user.isMustChangePassword()
        || user.getPasswordHash() == null
        || !passwords.matches(currentPassword, user.getPasswordHash())) {
      throw AuthException.invalidCredentials();
    }
    passwordPolicy.validate(newPassword, user.getEmail(), user.getFullName());
    boolean inspectorWebLogin =
        clientType == ClientType.WEB
            && user.roleValues().contains(com.smartdroneinspection.shared.auth.Roles.INSPECTOR)
            && !user.isOtpVerified();
    if (inspectorWebLogin && !loginOtp.isReady()) {
      throw new AuthException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "OTP_NOT_CONFIGURED",
          "Inspector web verification is not configured.");
    }
    if (inspectorWebLogin && !loginOtp.hasDeliveryChannel(user)) {
      throw new AuthException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "OTP_CHANNEL_UNAVAILABLE",
          "No sign-in verification method is configured for this account.");
    }
    user.setPasswordHash(passwords.encode(newPassword));
    user.incrementAuthVersion();
    revokeAllSessions(user.getId(), "initial-password-change");
    if (inspectorWebLogin) {
      audit.record(
          user.getId(),
          user.getId(),
          "AUTH_INITIAL_PASSWORD_CHANGED_OTP_REQUIRED",
          "SUCCESS",
          ipAddress,
          userAgent,
          correlationId);
      return new AuthResult(loginOtp.createChallenge(user, ipAddress), null);
    }
    AuthResult result = createSession(user, clientType);
    audit.record(
        user.getId(),
        user.getId(),
        "AUTH_INITIAL_PASSWORD_CHANGED",
        "SUCCESS",
        ipAddress,
        userAgent,
        correlationId);
    return result;
  }

  @Transactional(noRollbackFor = AuthException.class)
  public AuthResult verifyLoginOtp(
      String challengeToken,
      String code,
      ClientType clientType,
      String ipAddress,
      String userAgent,
      String correlationId) {
    if (clientType != ClientType.WEB) {
      throw AuthException.invalidCredentials();
    }
    User user = loginOtp.verify(challengeToken, code, ipAddress);
    user.setOtpVerified(true);
    user.recordSuccessfulLogin(ipAddress);
    AuthResult result = createSession(user, clientType);
    audit.record(
        user.getId(),
        user.getId(),
        "AUTH_LOGIN_OTP_VERIFIED",
        "SUCCESS",
        ipAddress,
        userAgent,
        correlationId);
    return result;
  }

  @Transactional(noRollbackFor = AuthException.class)
  public void sendLoginOtp(
      String challengeToken,
      String channel,
      String ipAddress,
      String userAgent,
      String correlationId) {
    if (channel == null) throw AuthException.invalidCredentials();
    com.smartdroneinspection.users.domain.enums.LoginOtpChannel otpChannel;
    try {
      otpChannel = com.smartdroneinspection.users.domain.enums.LoginOtpChannel.valueOf(channel);
    } catch (IllegalArgumentException exception) {
      throw AuthException.invalidCredentials();
    }
    loginOtp.send(challengeToken, otpChannel, ipAddress);
  }

  @Transactional(noRollbackFor = AuthException.class)
  public AuthResult refresh(
      String rawToken,
      ClientType expectedClient,
      String ipAddress,
      String userAgent,
      String correlationId) {
    String hash = tokenHash(rawToken);
    AuthSession session =
        sessions.findForUpdateByTokenHash(hash).orElseThrow(AuthException::invalidCredentials);
    Instant now = Instant.now();

    if (session.isConsumedHash(hash)) {
      revokeSession(session, "refresh-token-reuse");
      audit.record(
          null,
          session.getUser().getId(),
          "AUTH_REFRESH_REUSE",
          "DENIED",
          ipAddress,
          userAgent,
          correlationId);
      throw AuthException.invalidCredentials();
    }
    if (!session.getExpiresAt().isAfter(now)
        || !session.active(now)
        || session.getClientType() != expectedClient
        || !session.getUser().active()) {
      revokeSession(session, "refresh-rejected");
      throw AuthException.invalidCredentials();
    }

    String nextRawToken = AuthCrypto.randomToken();
    session.rotateToken(tokenHash(nextRawToken), now);
    sessions.saveAndFlush(session);
    var access = accessTokens.issue(session.getUser(), session);
    audit.record(
        session.getUser().getId(),
        session.getUser().getId(),
        "AUTH_REFRESH",
        "SUCCESS",
        ipAddress,
        userAgent,
        correlationId);
    return authenticated(session.getUser(), access.value(), access.expiresAt(), nextRawToken);
  }

  @Transactional
  public void logout(String rawToken, String ipAddress, String userAgent, String correlationId) {
    if (rawToken == null || rawToken.isBlank()) {
      return;
    }
    sessions
        .findForUpdateByTokenHash(tokenHash(rawToken))
        .ifPresent(
            session -> {
              revokeSession(session, "logout");
              audit.record(
                  session.getUser().getId(),
                  session.getUser().getId(),
                  "AUTH_LOGOUT",
                  "SUCCESS",
                  ipAddress,
                  userAgent,
                  correlationId);
            });
  }

  @Transactional
  public void logoutAll(UUID userId, String ipAddress, String userAgent, String correlationId) {
    User user = users.findDetailedById(userId).orElseThrow(AuthException::invalidCredentials);
    revokeAllSessions(userId, "logout-all");
    user.incrementAuthVersion();
    audit.record(userId, userId, "AUTH_LOGOUT_ALL", "SUCCESS", ipAddress, userAgent, correlationId);
    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new UserSecurityAlertEvent(
              user.getId(),
              user.getEmail(),
              user.getFullName(),
              "SESSIONS_REVOKED_ALL",
              null,
              Instant.now()));
    }
  }

  @Transactional
  public UserResponse updateVisionFallbackPreference(UUID userId, boolean enabled) {
    User user =
        users
            .findDetailedById(userId)
            .filter(User::active)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.UNAUTHORIZED,
                        "ACCOUNT_INACTIVE",
                        "Authentication is required."));
    if (!user.roleValues().contains(com.smartdroneinspection.shared.auth.Roles.INSPECTOR)) {
      throw new AuthException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Only an Inspector can update the AI fallback preference.");
    }
    user.setVisionFallbackEnabled(enabled);
    return toResponse(user);
  }

  @Transactional
  public UserResponse updateAvatar(UUID userId, String avatarUrl) {
    User user =
        users
            .findDetailedById(userId)
            .filter(User::active)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.UNAUTHORIZED,
                        "ACCOUNT_INACTIVE",
                        "Authentication is required."));
    user.setAvatarUrl(avatarUrl != null && !avatarUrl.isBlank() ? avatarUrl.trim() : null);
    return toResponse(users.saveAndFlush(user));
  }

  @Transactional
  public UserResponse updateProfile(
      UUID userId, com.smartdroneinspection.users.api.dto.request.UpdateProfileRequest request) {
    User user =
        users
            .findDetailedById(userId)
            .filter(User::active)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.UNAUTHORIZED,
                        "ACCOUNT_INACTIVE",
                        "Authentication is required."));
    user.setFullName(request.fullName().trim());
    String normalizedPhone =
        request.phoneNumber() != null && !request.phoneNumber().isBlank()
            ? request.phoneNumber().trim()
            : null;
    user.setPhoneNumber(normalizedPhone);
    return toResponse(users.saveAndFlush(user));
  }

  @Transactional
  public UserResponse updatePilotLicense(
      UUID userId,
      com.smartdroneinspection.users.api.dto.request.UpdatePilotLicenseRequest request) {
    User user =
        users
            .findDetailedById(userId)
            .filter(User::active)
            .orElseThrow(
                () -> new AuthException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    InspectorProfile profile =
        inspectorProfiles.findById(userId).orElseGet(() -> new InspectorProfile(userId));
    String licenseClass = pilotLicenseClassService.requireActiveName(request.licenseClass());
    profile.updatePilotLicense(
        request.licenseNumber().trim(),
        licenseClass,
        request.expiresAt(),
        request.fileKey() == null ? null : request.fileKey().trim());
    users.saveAndFlush(user);
    inspectorProfiles.saveAndFlush(profile);
    if (eventPublisher != null && profile.getPilotLicenseExpiresAt() != null) {
      eventPublisher.publishEvent(
          new PilotLicenseUpdatedEvent(userId, profile.getPilotLicenseExpiresAt()));
    }
    return toResponse(user, profile);
  }

  @Transactional
  public UserResponse updatePayoutBankDetails(
      UUID userId,
      com.smartdroneinspection.users.api.dto.request.UpdatePayoutBankDetailsRequest request) {
    User user =
        users
            .findDetailedById(userId)
            .filter(User::active)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.UNAUTHORIZED,
                        "ACCOUNT_INACTIVE",
                        "Authentication is required."));
    InspectorProfile profile =
        inspectorProfiles.findById(userId).orElseGet(() -> new InspectorProfile(userId));
    profile.updatePayoutBankDetails(
        request.bankName(), request.accountNumber(), request.accountHolder(), request.bankBranch());
    inspectorProfiles.saveAndFlush(profile);
    return toResponse(user, profile);
  }

  @Transactional(readOnly = true)
  public UserResponse me(UUID userId) {
    User user =
        users
            .findDetailedById(userId)
            .filter(User::active)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.UNAUTHORIZED,
                        "ACCOUNT_INACTIVE",
                        "Authentication is required."));
    return toResponse(user);
  }

  @Transactional
  public void changePassword(
      UUID userId,
      String currentPassword,
      String newPassword,
      String ipAddress,
      String userAgent,
      String correlationId) {
    User user = users.findDetailedById(userId).orElseThrow(AuthException::invalidCredentials);
    if (user.getPasswordHash() == null
        || !passwords.matches(currentPassword, user.getPasswordHash())) {
      throw AuthException.invalidCredentials();
    }
    passwordPolicy.validate(newPassword, user.getEmail(), user.getFullName());
    user.setPasswordHash(passwords.encode(newPassword));
    user.incrementAuthVersion();
    revokeAllSessions(userId, "password-change");
    audit.record(
        userId, userId, "AUTH_PASSWORD_CHANGED", "SUCCESS", ipAddress, userAgent, correlationId);
    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new UserSecurityAlertEvent(
              user.getId(),
              user.getEmail(),
              user.getFullName(),
              "PASSWORD_CHANGED",
              null,
              Instant.now()));
    }
  }

  private AuthResult createSession(User user, ClientType clientType) {
    Instant now = Instant.now();
    Instant expiresAt = now.plus(properties.getRefreshTokenTtl());
    String rawRefreshToken = AuthCrypto.randomToken();
    AuthSession session =
        sessions.save(
            new AuthSession(user, clientType, tokenHash(rawRefreshToken), now, expiresAt));
    var access = accessTokens.issue(user, session);
    return authenticated(user, access.value(), access.expiresAt(), rawRefreshToken);
  }

  private AuthResult authenticated(
      User user, String accessToken, Instant expiresAt, String refreshToken) {
    long expiresIn = Math.max(0, expiresAt.getEpochSecond() - Instant.now().getEpochSecond());
    return new AuthResult(
        new AuthFlowResponse(
            AuthStep.AUTHENTICATED, accessToken, refreshToken, expiresIn, toResponse(user)),
        refreshToken);
  }

  private UserResponse toResponse(User user) {
    return toResponse(
        user,
        inspectorProfiles
            .findById(user.getId())
            .orElseGet(() -> new InspectorProfile(user.getId())));
  }

  private UserResponse toResponse(User user, InspectorProfile profile) {
    return new UserResponse(
        user.getId(),
        user.getEmail(),
        user.getFullName(),
        user.getPhoneNumber(),
        user.getAvatarUrl(),
        user.roleValues(),
        user.isVisionFallbackEnabled(),
        profile.getPilotLicenseNumber(),
        profile.getPilotLicenseClass(),
        profile.getPilotLicenseExpiresAt(),
        profile.getPilotLicenseFileKey(),
        profile.getPayoutBankName(),
        profile.getPayoutBankAccountNumber(),
        profile.getPayoutBankAccountHolder(),
        profile.getPayoutBankBranch(),
        user.getStatus() != null ? user.getStatus().name() : null);
  }

  public void revokeAllSessions(UUID userId, String reason) {
    sessions
        .findByUser_IdAndRevokedAtIsNull(userId)
        .forEach(session -> revokeSession(session, reason));
  }

  private void revokeSession(AuthSession session, String reason) {
    session.revoke(reason);
  }

  private String tokenHash(String rawToken) {
    return AuthCrypto.hmacSha256Hex(rawToken, tokenPepper);
  }

  public record AuthResult(AuthFlowResponse response, String refreshToken) {}
}
