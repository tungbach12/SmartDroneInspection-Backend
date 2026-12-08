package com.smartdroneinspection.users.domain;

import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "users")
public class User {

  @Id @GeneratedValue private UUID id;

  @Column(nullable = false, length = 320)
  private String email;

  @Column(name = "normalized_email", nullable = false, unique = true, length = 320)
  private String normalizedEmail;

  @Column(name = "full_name", nullable = false, length = 200)
  private String fullName;

  @Column(name = "phone_number", length = 32)
  private String phoneNumber;

  @Column(name = "avatar_url", columnDefinition = "text")
  private String avatarUrl;

  @Column(name = "password_hash", length = 1024)
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  private UserStatus status;

  @Column(name = "auth_version", nullable = false)
  private int authVersion;

  @Column(name = "failed_login_count", nullable = false)
  private int failedLoginCount;

  @Column(name = "lockout_until")
  private Instant lockoutUntil;

  @Column(name = "must_change_password", nullable = false)
  private boolean mustChangePassword;

  @Column(name = "vision_fallback_enabled", nullable = false)
  private boolean visionFallbackEnabled = true;

  @Column(name = "otp_verified", nullable = false)
  private boolean otpVerified = false;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", length = 32)
  private UserRole role;

  protected User() {}

  public User(String email, String fullName, String passwordHash, UserStatus status) {
    this(email, fullName, null, null, passwordHash, status);
  }

  public User(
      String email,
      String fullName,
      String phoneNumber,
      String avatarUrl,
      String passwordHash,
      UserStatus status) {
    this.email = email;
    this.normalizedEmail = normalizeEmail(email);
    this.fullName = fullName;
    this.phoneNumber = phoneNumber;
    this.avatarUrl = avatarUrl;
    this.passwordHash = passwordHash;
    this.status = status;
    this.createdAt = Instant.now();
    this.updatedAt = this.createdAt;
  }

  public static String normalizeEmail(String value) {
    return value.trim().toLowerCase(java.util.Locale.ROOT);
  }

  public UUID getId() {
    return id;
  }

  public String getEmail() {
    return email;
  }

  public String getFullName() {
    return fullName;
  }

  public String getPhoneNumber() {
    return phoneNumber;
  }

  public void setPhoneNumber(String phoneNumber) {
    this.phoneNumber = phoneNumber;
    this.updatedAt = Instant.now();
  }

  public String getAvatarUrl() {
    return avatarUrl;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setAvatarUrl(String avatarUrl) {
    this.avatarUrl = avatarUrl;
    this.updatedAt = Instant.now();
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public UserStatus getStatus() {
    return status;
  }

  public void setFullName(String fullName) {
    this.fullName = fullName;
    this.updatedAt = Instant.now();
  }

  public void approveAsCustomer() {
    updateAccessProfile(List.of(UserRole.CUSTOMER));
    this.status = UserStatus.ACTIVE;
    this.otpVerified = true;
    this.updatedAt = Instant.now();
  }

  public int getAuthVersion() {
    return authVersion;
  }

  public boolean isMustChangePassword() {
    return mustChangePassword;
  }

  public boolean isVisionFallbackEnabled() {
    return visionFallbackEnabled;
  }

  public void setVisionFallbackEnabled(boolean visionFallbackEnabled) {
    this.visionFallbackEnabled = visionFallbackEnabled;
    this.updatedAt = Instant.now();
  }

  public UserRole getRole() {
    return role;
  }

  public void addRole(UserRole role) {
    if (role == null) {
      return;
    }
    if (this.role != null && this.role != role) {
      throw new IllegalArgumentException(
          "User already has role " + this.role + "; use replaceRoles to assign a new role.");
    }
    this.role = role;
  }

  public void replaceRoles(List<UserRole> nextRoles) {
    if (nextRoles == null) {
      this.role = null;
      return;
    }
    List<UserRole> distinct =
        nextRoles.stream().filter(java.util.Objects::nonNull).distinct().toList();
    if (distinct.size() > 1) {
      throw new IllegalArgumentException("Exactly one role is allowed per user.");
    }
    this.role = distinct.isEmpty() ? null : distinct.getFirst();
  }

  public List<String> roleValues() {
    return role == null ? List.of() : List.of(role.value());
  }

  public void recordSuccessfulLogin(String ip) {
    failedLoginCount = 0;
    lockoutUntil = null;
    updatedAt = Instant.now();
  }

  public void recordFailedLogin() {
    failedLoginCount++;
    if (failedLoginCount >= 5) {
      lockoutUntil = Instant.now().plusSeconds(15 * 60L);
      failedLoginCount = 0;
    }
    updatedAt = Instant.now();
  }

  public boolean active() {
    return status == UserStatus.ACTIVE
        && (lockoutUntil == null || lockoutUntil.isBefore(Instant.now()));
  }

  public void setPasswordHash(String passwordHash) {
    this.passwordHash = passwordHash;
    this.mustChangePassword = false;
    this.updatedAt = Instant.now();
  }

  public void requirePasswordChange() {
    this.mustChangePassword = true;
  }

  public void activate() {
    this.status = UserStatus.ACTIVE;
    this.updatedAt = Instant.now();
  }

  public void disable(UserStatus nextStatus) {
    this.status = nextStatus;
    this.authVersion++;
    this.updatedAt = Instant.now();
  }

  public void updateAccessProfile(List<UserRole> roles) {
    replaceRoles(roles);
    incrementAuthVersion();
  }

  public boolean isOtpVerified() {
    return otpVerified;
  }

  public void setOtpVerified(boolean otpVerified) {
    this.otpVerified = otpVerified;
    this.updatedAt = Instant.now();
  }

  public void incrementAuthVersion() {
    this.authVersion++;
    this.updatedAt = Instant.now();
  }
}
