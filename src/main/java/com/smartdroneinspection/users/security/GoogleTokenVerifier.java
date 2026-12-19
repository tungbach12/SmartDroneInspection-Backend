package com.smartdroneinspection.users.security;

import com.smartdroneinspection.shared.config.AuthProperties;
import com.smartdroneinspection.shared.exception.AuthException;
import com.smartdroneinspection.users.domain.User;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

@Component
public class GoogleTokenVerifier {

  private final AuthProperties properties;
  private final JwtDecoder decoder;

  @Autowired
  public GoogleTokenVerifier(AuthProperties properties) {
    var requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofSeconds(5));
    requestFactory.setReadTimeout(Duration.ofSeconds(5));
    this.properties = properties;
    this.decoder =
        NimbusJwtDecoder.withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
            .restOperations(new RestTemplate(requestFactory))
            .build();
  }

  GoogleTokenVerifier(AuthProperties properties, JwtDecoder decoder) {
    this.properties = properties;
    this.decoder = decoder;
  }

  public VerifiedGmail verifyGmail(String idToken) {
    String clientId = properties.getGoogle().getClientId();
    if (clientId == null || clientId.isBlank()) {
      throw new AuthException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "GOOGLE_SIGN_IN_DISABLED",
          "Google Sign-In is not configured on this server.");
    }

    Jwt token;
    try {
      token = decoder.decode(idToken);
    } catch (JwtException | IllegalArgumentException exception) {
      throw invalidCredential();
    }

    String issuer = token.getClaimAsString("iss");
    if ((!"accounts.google.com".equals(issuer) && !"https://accounts.google.com".equals(issuer))
        || token.getAudience() == null
        || !token.getAudience().contains(clientId)
        || (token.hasClaim("azp") && !clientId.equals(token.getClaimAsString("azp")))
        || token.getExpiresAt() == null
        || token.getSubject() == null
        || token.getSubject().isBlank()) {
      throw invalidCredential();
    }

    String email =
        token.hasClaim("email") ? User.normalizeEmail(token.getClaimAsString("email")) : "";
    if (!Boolean.TRUE.equals(token.getClaimAsBoolean("email_verified"))
        || email.length() <= "@gmail.com".length()
        || !email.endsWith("@gmail.com")) {
      throw new AuthException(
          HttpStatus.FORBIDDEN, "GOOGLE_GMAIL_REQUIRED", "Choose a verified Gmail address.");
    }
    String name = token.getClaimAsString("name");
    String fullName =
        name == null || name.isBlank() ? email.substring(0, email.indexOf('@')) : name.strip();
    int maxNameLength = 200;
    if (fullName.codePointCount(0, fullName.length()) > maxNameLength) {
      fullName = fullName.substring(0, fullName.offsetByCodePoints(0, maxNameLength));
    }
    return new VerifiedGmail(email, fullName);
  }

  public record VerifiedGmail(String email, String fullName) {}

  private AuthException invalidCredential() {
    return new AuthException(
        HttpStatus.UNAUTHORIZED,
        "INVALID_GOOGLE_TOKEN",
        "Google Sign-In failed. Please try again.");
  }
}
