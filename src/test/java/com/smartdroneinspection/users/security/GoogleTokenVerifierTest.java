package com.smartdroneinspection.users.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.shared.config.AuthProperties;
import com.smartdroneinspection.shared.exception.AuthException;
import com.smartdroneinspection.users.security.GoogleTokenVerifier.VerifiedGmail;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

class GoogleTokenVerifierTest {

  private static final String CLIENT_ID = "test-google-client";
  private final AuthProperties properties = new AuthProperties();
  private final JwtDecoder decoder = mock(JwtDecoder.class);
  private final GoogleTokenVerifier verifier = new GoogleTokenVerifier(properties, decoder);

  @BeforeEach
  void configureClient() {
    properties.getGoogle().setClientId(CLIENT_ID);
  }

  @Test
  void acceptsVerifiedGmailForConfiguredClient() {
    stubClaims(CLIENT_ID, "https://accounts.google.com", "Customer@gmail.com", true);
    assertThat(verifier.verifyGmail("credential"))
        .isEqualTo(new VerifiedGmail("customer@gmail.com", "Customer Name"));
  }

  @ParameterizedTest
  @CsvSource({
    "other-client,https://accounts.google.com,customer@gmail.com,true,INVALID_GOOGLE_TOKEN",
    "test-google-client,https://issuer.example,customer@gmail.com,true,INVALID_GOOGLE_TOKEN",
    "test-google-client,https://accounts.google.com,customer@gmail.com,false,GOOGLE_GMAIL_REQUIRED",
    "test-google-client,https://accounts.google.com,customer@example.test,true,GOOGLE_GMAIL_REQUIRED"
  })
  void rejectsUnusableClaims(
      String audience, String issuer, String email, boolean verified, String code) {
    stubClaims(audience, issuer, email, verified);
    assertThatThrownBy(() -> verifier.verifyGmail("credential"))
        .isInstanceOfSatisfying(
            AuthException.class, error -> assertThat(error.code()).isEqualTo(code));
  }

  @Test
  void returnsGenericFailureForInvalidCredential() {
    when(decoder.decode("credential")).thenThrow(new JwtException("internal verification error"));
    assertThatThrownBy(() -> verifier.verifyGmail("credential"))
        .isInstanceOfSatisfying(
            AuthException.class,
            error -> {
              assertThat(error.code()).isEqualTo("INVALID_GOOGLE_TOKEN");
              assertThat(error.getMessage()).doesNotContain("internal verification error");
            });
  }

  @Test
  void requiresConfiguredClient() {
    properties.getGoogle().setClientId("");
    assertThatThrownBy(() -> verifier.verifyGmail("credential"))
        .isInstanceOfSatisfying(
            AuthException.class,
            error -> assertThat(error.code()).isEqualTo("GOOGLE_SIGN_IN_DISABLED"));
  }

  private void stubClaims(String audience, String issuer, String email, boolean verified) {
    Jwt jwt =
        Jwt.withTokenValue("credential")
            .header("alg", "RS256")
            .claim("iss", issuer)
            .audience(List.of(audience))
            .subject("google-subject")
            .expiresAt(Instant.now().plusSeconds(60))
            .claim("email", email)
            .claim("name", " Customer Name ")
            .claim("email_verified", verified)
            .build();
    when(decoder.decode("credential")).thenReturn(jwt);
  }
}
