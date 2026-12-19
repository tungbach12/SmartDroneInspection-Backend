package com.smartdroneinspection.users;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Public users-module boundary for feature authorization checks. */
public interface UserAccess {

  Optional<ActiveUser> findActiveUser(UUID userId);

  boolean hasPausedNewAssignments(UUID inspectorId);

  void requireInspectorAcceptingNewAssignments(UUID inspectorId);

  default Optional<ServiceManagerContact> findActiveServiceManager(UUID userId) {
    return Optional.empty();
  }

  default List<ServiceManagerContact> listActiveServiceManagers() {
    return List.of();
  }

  /** Contact projection for Customer-visible service-request coordination. */
  record ServiceManagerContact(
      UUID id, String fullName, String email, String phoneNumber, String avatarUrl) {}

  Optional<ActiveUser> findUser(UUID userId);

  default List<ActiveUser> listActiveInspectorPartners() {
    return List.of();
  }

  default List<ActiveUser> listActiveInspectors() {
    return listActiveInspectorPartners();
  }

  default List<ActiveUser> listActiveManagers() {
    return List.of();
  }

  default List<ActiveUser> listActiveAdmins() {
    return List.of();
  }

  record PayoutBankDetails(
      String bankName, String accountNumber, String accountHolder, String bankBranch) {
    public boolean isComplete() {
      return bankName != null
          && !bankName.isBlank()
          && accountNumber != null
          && !accountNumber.isBlank()
          && accountHolder != null
          && !accountHolder.isBlank();
    }
  }

  default Optional<PayoutBankDetails> findInspectorPayoutBankDetails(UUID inspectorUserId) {
    return Optional.empty();
  }

  boolean isVisionFallbackEnabled(UUID userId);

  ProvisionedWorkforceMember provisionWorkforceUser(
      UUID actorId,
      String email,
      String fullName,
      Set<String> roles,
      String ipAddress,
      String userAgent,
      String correlationId);

  void recordSecurityAudit(
      UUID actorUserId,
      UUID aggregateId,
      String action,
      String afterStatus,
      String ipAddress,
      String userAgent,
      String correlationId);

  void recordInspectorFlightLog(
      UUID inspectorUserId,
      String flightCode,
      java.time.LocalDate flightDate,
      String missionTitle,
      String droneModel,
      String droneSerialNumber,
      String location,
      int flightDurationMinutes,
      String inspectionType,
      String outcomeNotes);

  record ActiveUser(
      UUID id,
      Set<String> roles,
      String fullName,
      String email,
      String pilotLicenseNumber,
      String pilotLicenseClass,
      java.time.Instant pilotLicenseExpiresAt,
      String pilotLicenseFileKey,
      String avatarUrl,
      String phoneNumber) {

    /** Keeps the pre-phone projection constructor source-compatible. */
    public ActiveUser(
        UUID id,
        Set<String> roles,
        String fullName,
        String email,
        String pilotLicenseNumber,
        String pilotLicenseClass,
        java.time.Instant pilotLicenseExpiresAt,
        String pilotLicenseFileKey,
        String avatarUrl) {
      this(
          id,
          roles,
          fullName,
          email,
          pilotLicenseNumber,
          pilotLicenseClass,
          pilotLicenseExpiresAt,
          pilotLicenseFileKey,
          avatarUrl,
          null);
    }

    public ActiveUser(
        UUID id,
        Set<String> roles,
        String fullName,
        String email,
        String pilotLicenseNumber,
        String pilotLicenseClass,
        java.time.Instant pilotLicenseExpiresAt,
        String pilotLicenseFileKey) {
      this(
          id,
          roles,
          fullName,
          email,
          pilotLicenseNumber,
          pilotLicenseClass,
          pilotLicenseExpiresAt,
          pilotLicenseFileKey,
          null,
          null);
    }

    public ActiveUser(
        UUID id,
        Set<String> roles,
        String pilotLicenseNumber,
        String pilotLicenseClass,
        java.time.LocalDate pilotLicenseExpiresAt,
        String pilotLicenseFileKey) {
      this(
          id,
          roles,
          null,
          null,
          pilotLicenseNumber,
          pilotLicenseClass,
          pilotLicenseExpiresAt == null
              ? null
              : pilotLicenseExpiresAt.atStartOfDay(java.time.ZoneOffset.UTC).toInstant(),
          pilotLicenseFileKey,
          null,
          null);
    }

    public ActiveUser(UUID id, Set<String> roles, String fullName, String email) {
      this(id, roles, fullName, email, null, null, null, null, null, null);
    }

    public ActiveUser(UUID id, Set<String> roles, String fullName) {
      this(id, roles, fullName, null, null, null, null, null, null, null);
    }

    public ActiveUser(UUID id, Set<String> roles) {
      this(id, roles, null, null, null, null, null, null, null, null);
    }

    public ActiveUser {
      roles = Set.copyOf(roles);
    }

    /**
     * Phase-2 bridge: the owning customer user for customer-scoped resources. A customer owns its
     * own data, so this is the user's own id; null for inspectors, managers, and admins.
     */
    public UUID ownerCustomerId() {
      return hasRole("CUSTOMER") ? id : null;
    }

    public boolean isServiceManager() {
      return hasRole("MANAGER");
    }

    public boolean hasRole(String role) {
      return roles.contains(role);
    }

    public boolean hasValidPilotLicense(java.time.Instant at) {
      java.time.Instant checkTime = at != null ? at : java.time.Instant.now();
      return pilotLicenseNumber != null
          && !pilotLicenseNumber.isBlank()
          && pilotLicenseFileKey != null
          && !pilotLicenseFileKey.isBlank()
          && pilotLicenseExpiresAt != null
          && pilotLicenseExpiresAt.isAfter(checkTime);
    }

    /**
     * Checks whether the pilot's license class is qualified for a Category 3+ UAV (MTOW >= 2 kg)
     * under Decree 288/2025/ND-CP Article 27. Explicit Class A ("CLASS_A", "HANG_A", "HẠNG A") is
     * restricted to < 2 kg (Category 2 VLOS) and is rejected for MTOW >= 2 kg.
     */
    public boolean hasRecognizedPilotLicenseClass() {
      if (pilotLicenseClass == null || pilotLicenseClass.isBlank()) {
        return false;
      }
      String norm = pilotLicenseClass.trim().toUpperCase(java.util.Locale.ROOT);
      return isClassA(norm) || isClassB(norm);
    }

    public boolean isLicenseClassQualifiedFor(boolean requiresClassB) {
      if (!hasRecognizedPilotLicenseClass()) {
        return false;
      }
      if (!requiresClassB) {
        return true;
      }
      return isClassB(pilotLicenseClass.trim().toUpperCase(java.util.Locale.ROOT));
    }

    /** Applies the conservative class requirement when MTOW is unknown. */
    public boolean isLicenseClassQualifiedForDrone(boolean mtowKnown, boolean requiresClassB) {
      return hasRecognizedPilotLicenseClass()
          && mtowKnown
          && isLicenseClassQualifiedFor(requiresClassB);
    }

    private static boolean isClassA(String normalized) {
      return normalized.equals("CLASS_A")
          || normalized.equals("CLASS A")
          || normalized.equals("HẠNG A")
          || normalized.equals("HANG A")
          || normalized.equals("A");
    }

    private static boolean isClassB(String normalized) {
      return normalized.equals("CLASS_B")
          || normalized.equals("CLASS B")
          || normalized.equals("HẠNG B")
          || normalized.equals("HANG B")
          || normalized.equals("B");
    }

    /**
     * Partner-inspector distinction for read authorization. Tenancy is now per-record: a partner
     * inspection is identified by {@code Inspection.partnerAssignment}, not by an org-coupled actor
     * zone. Any active Inspector may be assigned; the per-record flag separates partner reads.
     */
    public boolean isInspectorPartner() {
      return hasRole("INSPECTOR");
    }
  }

  /** A workforce user, free of persistence types. */
  record WorkforceMember(UUID id, String email, String fullName, Set<String> roles, String status) {

    public WorkforceMember {
      roles = Set.copyOf(roles);
    }
  }

  /**
   * A newly provisioned workforce user together with its one-time temporary password. The password
   * is returned once, at creation time only, and is never logged or persisted in plain text.
   */
  record ProvisionedWorkforceMember(WorkforceMember member, String temporaryPassword) {}
}
