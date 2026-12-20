package com.smartdroneinspection.users.api;

import static com.smartdroneinspection.users.api.AuthHttpSupport.clientIp;
import static com.smartdroneinspection.users.api.AuthHttpSupport.correlationId;
import static com.smartdroneinspection.users.api.AuthHttpSupport.userAgent;

import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.config.AuthProperties;
import com.smartdroneinspection.users.api.dto.request.GoogleLoginRequest;
import com.smartdroneinspection.users.api.dto.request.GoogleRegistrationRequest;
import com.smartdroneinspection.users.api.dto.request.InitialPasswordChangeRequest;
import com.smartdroneinspection.users.api.dto.request.InspectorApplicationSubmissionRequest;
import com.smartdroneinspection.users.api.dto.request.LoginRequest;
import com.smartdroneinspection.users.api.dto.request.OrganizationRegistrationRequest;
import com.smartdroneinspection.users.api.dto.request.PasswordChangeRequest;
import com.smartdroneinspection.users.api.dto.request.SendLoginOtpRequest;
import com.smartdroneinspection.users.api.dto.request.VerifyLoginOtpRequest;
import com.smartdroneinspection.users.api.dto.response.AuthFlowResponse;
import com.smartdroneinspection.users.api.dto.response.GoogleSignInConfigResponse;
import com.smartdroneinspection.users.api.dto.response.OrganizationRegistrationResponse;
import com.smartdroneinspection.users.api.dto.response.UserResponse;
import com.smartdroneinspection.users.domain.enums.ClientType;
import com.smartdroneinspection.users.service.AuthService;
import com.smartdroneinspection.users.service.OrganizationRegistrationService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class BrowserAuthController {

  private final AuthService auth;
  private final OrganizationRegistrationService registration;
  private final RefreshCookieService cookies;
  private final AuthProperties properties;
  private final com.smartdroneinspection.users.service.RegistrationOtpService registrationOtp;
  private final com.smartdroneinspection.users.service.PasswordResetService passwordReset;

  public BrowserAuthController(
      AuthService auth,
      OrganizationRegistrationService registration,
      RefreshCookieService cookies,
      AuthProperties properties,
      com.smartdroneinspection.users.service.RegistrationOtpService registrationOtp,
      com.smartdroneinspection.users.service.PasswordResetService passwordReset) {
    this.auth = auth;
    this.registration = registration;
    this.cookies = cookies;
    this.properties = properties;
    this.registrationOtp = registrationOtp;
    this.passwordReset = passwordReset;
  }

  @GetMapping("/csrf")
  public ApiResponse<CsrfToken> csrf(CsrfToken token) {
    return ApiResponse.success(token);
  }

  @PostMapping("/password-reset/otp/send")
  public ResponseEntity<
          ApiResponse<com.smartdroneinspection.users.api.dto.response.SendPasswordResetOtpResponse>>
      sendPasswordResetOtp(
          @Valid @RequestBody
              com.smartdroneinspection.users.api.dto.request.SendPasswordResetOtpRequest body,
          HttpServletRequest request) {
    var response = passwordReset.sendOtp(body.email(), clientIp(request));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(response));
  }

  @PostMapping("/password-reset/confirm")
  public ResponseEntity<ApiResponse<Void>> confirmPasswordReset(
      @Valid @RequestBody
          com.smartdroneinspection.users.api.dto.request.ConfirmPasswordResetRequest body,
      HttpServletRequest request) {
    passwordReset.confirmPasswordReset(
        body.email(),
        body.challengeToken(),
        body.code(),
        body.newPassword(),
        clientIp(request),
        userAgent(request),
        correlationId(request));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(null));
  }

  @PostMapping("/registration/otp/send")
  public ResponseEntity<
          ApiResponse<
              com.smartdroneinspection.users.service.RegistrationOtpService
                  .RegistrationOtpSendResponse>>
      sendRegistrationOtp(
          @Valid @RequestBody
              com.smartdroneinspection.users.api.dto.request.SendRegistrationOtpRequest body,
          HttpServletRequest request) {
    com.smartdroneinspection.users.domain.enums.LoginOtpChannel channel;
    try {
      channel = com.smartdroneinspection.users.domain.enums.LoginOtpChannel.valueOf(body.channel());
    } catch (Exception ex) {
      channel = com.smartdroneinspection.users.domain.enums.LoginOtpChannel.EMAIL;
    }
    String destination =
        channel == com.smartdroneinspection.users.domain.enums.LoginOtpChannel.SMS
                && body.phoneNumber() != null
                && !body.phoneNumber().isBlank()
            ? body.phoneNumber()
            : body.email();
    var response = registrationOtp.send(destination, channel, clientIp(request));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(response));
  }

  @PostMapping("/register")
  public ResponseEntity<ApiResponse<OrganizationRegistrationResponse>> register(
      @Valid @RequestBody OrganizationRegistrationRequest body, HttpServletRequest request) {
    var response =
        registration.register(body, clientIp(request), userAgent(request), correlationId(request));
    return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(response));
  }

  @PostMapping("/register-inspector")
  @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.GONE)
  public ApiResponse<Void> registerInspectorDeprecated() {
    throw new com.smartdroneinspection.shared.exception.BusinessException(
        org.springframework.http.HttpStatus.GONE,
        "INSPECTOR_REGISTRATION_REPLACED",
        "Submit an Inspector application for Manager review. Accounts are created only after approval.");
  }

  @PostMapping("/registration/inspector-application")
  public ResponseEntity<
          ApiResponse<com.smartdroneinspection.users.api.dto.response.InspectorApplicationResponse>>
      submitInspectorApplication(
          @Valid @RequestBody InspectorApplicationSubmissionRequest body,
          HttpServletRequest request) {
    var response =
        registration.submitInspectorApplication(
            body, clientIp(request), userAgent(request), correlationId(request));
    return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(response));
  }

  @PostMapping("/login")
  public ResponseEntity<ApiResponse<AuthFlowResponse>> login(
      @Valid @RequestBody LoginRequest body, HttpServletRequest request) {
    var result =
        auth.login(
            body.email(),
            body.password(),
            ClientType.WEB,
            clientIp(request),
            userAgent(request),
            correlationId(request));
    return webResponse(result);
  }

  @GetMapping("/google")
  public ResponseEntity<ApiResponse<GoogleSignInConfigResponse>> googleSignInConfig() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            ApiResponse.success(
                new GoogleSignInConfigResponse(properties.getGoogle().getClientId())));
  }

  @PostMapping("/google")
  public ResponseEntity<ApiResponse<AuthFlowResponse>> loginWithGoogle(
      @Valid @RequestBody GoogleLoginRequest body, HttpServletRequest request) {
    var result =
        auth.loginWithGoogle(
            body.idToken(), clientIp(request), userAgent(request), correlationId(request));
    return webResponse(result);
  }

  @PostMapping("/google/register")
  public ResponseEntity<ApiResponse<AuthFlowResponse>> registerWithGoogle(
      @Valid @RequestBody GoogleRegistrationRequest body, HttpServletRequest request) {
    return webResponse(
        auth.registerWithGoogle(
            body.idToken(), clientIp(request), userAgent(request), correlationId(request)));
  }

  @PostMapping("/otp/send")
  public ResponseEntity<ApiResponse<Void>> sendLoginOtp(
      @Valid @RequestBody SendLoginOtpRequest body, HttpServletRequest request) {
    auth.sendLoginOtp(
        body.challengeToken(),
        body.channel(),
        clientIp(request),
        userAgent(request),
        correlationId(request));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(null));
  }

  @PostMapping("/otp/verify")
  public ResponseEntity<ApiResponse<AuthFlowResponse>> verifyLoginOtp(
      @Valid @RequestBody VerifyLoginOtpRequest body, HttpServletRequest request) {
    var result =
        auth.verifyLoginOtp(
            body.challengeToken(),
            body.code(),
            ClientType.WEB,
            clientIp(request),
            userAgent(request),
            correlationId(request));
    return webResponse(result);
  }

  @PostMapping("/password/setup")
  public ResponseEntity<ApiResponse<AuthFlowResponse>> initialPassword(
      @Valid @RequestBody InitialPasswordChangeRequest body, HttpServletRequest request) {
    var result =
        auth.changeInitialPassword(
            body.email(),
            body.currentPassword(),
            body.password(),
            ClientType.WEB,
            clientIp(request),
            userAgent(request),
            correlationId(request));
    return webResponse(result);
  }

  @PostMapping("/refresh")
  public ResponseEntity<ApiResponse<AuthFlowResponse>> refresh(
      @CookieValue(name = RefreshCookieService.COOKIE_NAME) String refreshToken,
      HttpServletRequest request) {
    var result =
        auth.refresh(
            refreshToken,
            ClientType.WEB,
            clientIp(request),
            userAgent(request),
            correlationId(request));
    return webResponse(result);
  }

  @PostMapping("/logout")
  public ResponseEntity<Void> logout(HttpServletRequest request) {
    String refreshToken = cookieValue(request, RefreshCookieService.COOKIE_NAME);
    auth.logout(refreshToken, clientIp(request), userAgent(request), correlationId(request));
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
        .cacheControl(CacheControl.noStore())
        .build();
  }

  @PostMapping("/logout-all")
  public ResponseEntity<Void> logoutAll(
      @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
    auth.logoutAll(
        UUID.fromString(jwt.getSubject()),
        clientIp(request),
        userAgent(request),
        correlationId(request));
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
        .cacheControl(CacheControl.noStore())
        .build();
  }

  /**
   * @deprecated Use canonical {@code /api/v1/users/me} in {@link UserProfileController}.
   */
  @Deprecated(since = "v1.1", forRemoval = false)
  @GetMapping("/me")
  public ResponseEntity<ApiResponse<UserResponse>> me(@AuthenticationPrincipal Jwt jwt) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(auth.me(UUID.fromString(jwt.getSubject()))));
  }

  @PostMapping("/password/change")
  public ResponseEntity<Void> changePassword(
      @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody PasswordChangeRequest body,
      HttpServletRequest request) {
    auth.changePassword(
        UUID.fromString(jwt.getSubject()),
        body.currentPassword(),
        body.newPassword(),
        clientIp(request),
        userAgent(request),
        correlationId(request));
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
        .cacheControl(CacheControl.noStore())
        .build();
  }

  @PatchMapping("/profile/avatar")
  public ResponseEntity<ApiResponse<UserResponse>> updateAvatar(
      @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody com.smartdroneinspection.users.api.dto.request.UpdateAvatarRequest body) {
    var updated = auth.updateAvatar(UUID.fromString(jwt.getSubject()), body.avatarUrl());
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(ApiResponse.success(updated));
  }

  private ResponseEntity<ApiResponse<AuthFlowResponse>> webResponse(AuthService.AuthResult result) {
    var response = result.response();
    var browserSafe =
        new AuthFlowResponse(
            response.step(),
            response.accessToken(),
            null,
            response.accessTokenExpiresInSeconds(),
            response.user(),
            response.challengeToken(),
            response.availableOtpChannels());
    var builder = ResponseEntity.ok().cacheControl(CacheControl.noStore());
    if (result.refreshToken() != null) {
      builder.header(HttpHeaders.SET_COOKIE, cookies.create(result.refreshToken()).toString());
    }
    return builder.body(ApiResponse.success(browserSafe));
  }

  private String cookieValue(HttpServletRequest request, String name) {
    if (request.getCookies() == null) {
      return null;
    }
    return Arrays.stream(request.getCookies())
        .filter(cookie -> name.equals(cookie.getName()))
        .map(Cookie::getValue)
        .findFirst()
        .orElse(null);
  }
}
