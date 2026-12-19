package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.DroneFeatureConfig;
import com.smartdroneinspection.assets.repository.DroneFeatureConfigRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.contracts.api.dto.response.PartnerDronePageResponse;
import com.smartdroneinspection.contracts.api.dto.response.PartnerDroneResponse;
import com.smartdroneinspection.inspections.spi.PartnerReliabilityQuery;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PartnerRegistryService {

  private static final String INVALID_PARTNER_INSPECTOR = "INVALID_PARTNER_INSPECTOR";
  private static final String INVALID_PARTNER_DRONE = "INVALID_PARTNER_DRONE";
  private static final String PARTNER_NOT_FOUND = "PARTNER_NOT_FOUND";

  private final DroneRepository drones;
  private final UserAccess users;
  private final DroneFeatureConfigRepository featureConfigs;
  private final ObjectProvider<PartnerReliabilityQuery> reliabilityProvider;

  public PartnerRegistryService(DroneRepository drones, UserAccess users) {
    this(drones, users, null, null);
  }

  public PartnerRegistryService(
      DroneRepository drones, UserAccess users, DroneFeatureConfigRepository featureConfigs) {
    this(drones, users, featureConfigs, null);
  }

  @Autowired
  public PartnerRegistryService(
      DroneRepository drones,
      UserAccess users,
      DroneFeatureConfigRepository featureConfigs,
      ObjectProvider<PartnerReliabilityQuery> reliabilityProvider) {
    this.drones = drones;
    this.users = users;
    this.featureConfigs = featureConfigs;
    this.reliabilityProvider = reliabilityProvider;
  }

  @Transactional
  public InspectorOption registerInspector(UUID managerId, UUID inspectorUserId) {
    requireManager(managerId);
    UserAccess.ActiveUser inspector = requireActivePartnerInspector(inspectorUserId);
    return new InspectorOption(
        inspector.id(),
        inspector.fullName(),
        inspector.pilotLicenseExpiresAt(),
        inspector.avatarUrl());
  }

  @Transactional(readOnly = true)
  public InspectorOption getInspector(UUID managerId, UUID inspectorUserId) {
    requireViewer(managerId);
    UserAccess.ActiveUser inspector =
        users
            .findActiveUser(inspectorUserId)
            .filter(UserAccess.ActiveUser::isInspectorPartner)
            .filter(user -> user.hasValidPilotLicense(DemoClock.now()))
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND, PARTNER_NOT_FOUND, "Partner Inspector not found"));
    return new InspectorOption(
        inspector.id(),
        inspector.fullName(),
        inspector.pilotLicenseExpiresAt(),
        inspector.avatarUrl());
  }

  @Transactional
  public DroneOption registerDrone(UUID managerId, UUID droneId) {
    requireManager(managerId);
    Drone drone = drones.findWithLockById(droneId).orElseThrow(this::droneNotFound);
    Instant checkAt = DemoClock.now();
    if (drone.getInspectorOwnerId() == null
        || !drone.isEligibleForAssignment(checkAt)
        || !drone.hasKnownMtow()) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PARTNER_DRONE_INVALID",
          "Drone must be approved for an active Inspector partner with current registration");
    }
    UserAccess.ActiveUser inspector = requireActivePartnerInspector(drone.getInspectorOwnerId());
    if (!inspector.isLicenseClassQualifiedForDrone(
        drone.hasKnownMtow(), drone.requiresClassBForSafety())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_CLASS_INSUFFICIENT",
          "Inspector license class must qualify for the drone MTOW.");
    }
    return new DroneOption(
        drone.getId(),
        drone.getInspectorOwnerId(),
        drone.getSerialNumber(),
        drone.getModel(),
        !drone.getImageFileKeys().isEmpty(),
        drone.getMaxAltitudeMeters());
  }

  @Transactional
  public void setInspectorActive(UUID managerId, UUID inspectorUserId, boolean active) {
    requireManager(managerId);
    if (active) {
      requireActivePartnerInspector(inspectorUserId);
    }
  }

  @Transactional
  public void setDroneActive(UUID managerId, UUID droneId, boolean active) {
    requireManager(managerId);
    Drone drone =
        drones
            .findWithLockById(droneId)
            .filter(value -> value.getInspectorOwnerId() != null)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, PARTNER_NOT_FOUND, "Partner drone not found"));
    if (active) {
      UserAccess.ActiveUser inspector = requireActivePartnerInspector(drone.getInspectorOwnerId());
      if (!drone.isEligibleForAssignment(DemoClock.now())
          || !drone.hasKnownMtow()
          || !inspector.isLicenseClassQualifiedForDrone(
              drone.hasKnownMtow(), drone.requiresClassBForSafety())) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "PARTNER_DRONE_INVALID",
            "Drone registration, MTOW and Inspector license class must qualify before activation.");
      }
    }
  }

  @Transactional(readOnly = true)
  public List<InspectorOption> listInspectors(UUID managerId) {
    requireViewer(managerId);
    Instant now = DemoClock.now();
    return users.listActiveInspectorPartners().stream()
        .filter(UserAccess.ActiveUser::isInspectorPartner)
        .filter(user -> user.hasValidPilotLicense(now))
        .map(
            user ->
                new InspectorOption(
                    user.id(), user.fullName(), user.pilotLicenseExpiresAt(), user.avatarUrl()))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<DroneOption> listDrones(UUID managerId) {
    requireViewer(managerId);
    Instant now = DemoClock.now();
    return drones.findActivePartnerDrones().stream()
        .filter(drone -> drone.getInspectorOwnerId() != null)
        .filter(drone -> drone.isEligibleForAssignment(now))
        .filter(Drone::hasKnownMtow)
        .filter(drone -> !users.hasPausedNewAssignments(drone.getInspectorOwnerId()))
        .filter(drone -> isEligibleInspector(drone.getInspectorOwnerId(), now))
        .map(
            drone ->
                new DroneOption(
                    drone.getId(),
                    drone.getInspectorOwnerId(),
                    drone.getSerialNumber(),
                    drone.getModel(),
                    !drone.getImageFileKeys().isEmpty(),
                    drone.getMaxAltitudeMeters()))
        .toList();
  }

  @Transactional(readOnly = true)
  public PartnerDronePageResponse listDronesPaged(
      UUID managerId, int page, int pageSize, String search) {
    int safePage = Math.max(page, 1);
    int safePageSize = Math.min(Math.max(pageSize, 1), 100);
    String normalizedSearch =
        search != null && !search.isBlank() ? search.trim().toLowerCase() : null;
    List<PartnerDroneResponse> matching =
        listDrones(managerId).stream()
            .filter(
                option ->
                    normalizedSearch == null
                        || (option.serialNumber() != null
                            && option.serialNumber().toLowerCase().contains(normalizedSearch))
                        || (option.model() != null
                            && option.model().toLowerCase().contains(normalizedSearch)))
            .map(PartnerDroneResponse::from)
            .toList();
    long totalCount = matching.size();
    int totalPages = totalCount == 0 ? 0 : (int) Math.ceil((double) totalCount / safePageSize);
    int fromIndex = Math.min((safePage - 1) * safePageSize, matching.size());
    int toIndex = Math.min(fromIndex + safePageSize, matching.size());
    return new PartnerDronePageResponse(
        matching.subList(fromIndex, toIndex), safePage, safePageSize, totalCount, totalPages);
  }

  @Transactional(readOnly = true)
  public List<PartnerCandidateEvaluation.Result> evaluateCandidates(
      UUID managerId,
      Asset asset,
      Instant startAt,
      List<String> requiredFeatureCodes,
      List<Instant> recurringStarts,
      java.util.function.BiPredicate<UUID, UUID> contractConflict,
      java.util.function.BiPredicate<UUID, UUID> inspectionConflict) {
    requireViewer(managerId);
    Instant now = startAt != null ? startAt : DemoClock.now();
    List<String> required = requiredFeatureCodes == null ? List.of() : requiredFeatureCodes;
    java.util.Map<UUID, UserAccess.ActiveUser> inspectorsById =
        users.listActiveInspectorPartners().stream()
            .filter(UserAccess.ActiveUser::isInspectorPartner)
            .collect(java.util.stream.Collectors.toMap(UserAccess.ActiveUser::id, user -> user));
    PartnerReliabilityQuery reliabilityQuery =
        reliabilityProvider == null ? null : reliabilityProvider.getIfAvailable();
    Map<UUID, PartnerReliabilityQuery.ReliabilityCounts> reliabilityByInspector =
        reliabilityQuery == null
            ? Map.of()
            : reliabilityQuery.countsByInspectorIds(inspectorsById.keySet());
    return drones.findActivePartnerDrones().stream()
        .filter(drone -> drone.getInspectorOwnerId() != null)
        .filter(drone -> inspectorsById.containsKey(drone.getInspectorOwnerId()))
        .map(
            drone -> {
              UserAccess.ActiveUser inspector = inspectorsById.get(drone.getInspectorOwnerId());
              boolean ownerAndAvailable =
                  drone.isEligibleForAssignment(now) && drone.hasKnownMtow();
              List<Instant> windowStarts =
                  recurringStarts == null || recurringStarts.isEmpty()
                      ? List.of(now)
                      : recurringStarts;
              boolean qualifiesForWindow =
                  inspector.isLicenseClassQualifiedForDrone(
                          drone.hasKnownMtow(), drone.requiresClassBForSafety())
                      && windowStarts.stream()
                          .allMatch(
                              start ->
                                  inspector.hasValidPilotLicense(start)
                                      && drone.isEligibleForAssignment(start));
              PartnerCandidateEvaluation.Result evaluated =
                  PartnerCandidateEvaluation.evaluate(
                      inspector.id(),
                      drone.getId(),
                      inspector.fullName(),
                      inspector.avatarUrl(),
                      drone.getSerialNumber(),
                      drone.getModel(),
                      !drone.getImageFileKeys().isEmpty(),
                      inspector,
                      drone,
                      startAt,
                      contractConflict.test(inspector.id(), drone.getId()),
                      inspectionConflict.test(inspector.id(), drone.getId()),
                      ownerAndAvailable && qualifiesForWindow,
                      asset,
                      required);
              PartnerReliabilityQuery.ReliabilityCounts counts =
                  reliabilityByInspector.getOrDefault(
                      inspector.id(), PartnerReliabilityQuery.ReliabilityCounts.ZERO);
              return evaluated.withReliability(
                  counts.declineCount(),
                  counts.noShowCount(),
                  counts.abortCount(),
                  counts.averageRating(),
                  counts.ratingCount(),
                  counts.customerAverageRating(),
                  counts.managerAverageRating());
            })
        .sorted(
            java.util.Comparator.<PartnerCandidateEvaluation.Result>comparingInt(
                    result -> result.eligibility().ordinal())
                .thenComparing(
                    result -> result.inspectorName() == null ? "" : result.inspectorName(),
                    String.CASE_INSENSITIVE_ORDER)
                .thenComparing(
                    result -> result.droneSerialNumber() == null ? "" : result.droneSerialNumber(),
                    String.CASE_INSENSITIVE_ORDER))
        .toList();
  }

  @Transactional(readOnly = true)
  public PartnerCandidateEvaluation.Result evaluateCandidate(
      UUID managerId,
      UUID inspectorId,
      UUID droneId,
      Instant startAt,
      Instant endAt,
      Asset asset,
      List<String> requiredFeatureCodes,
      boolean contractScheduleConflict,
      boolean inspectionScheduleConflict) {
    requireViewer(managerId);
    UserAccess.ActiveUser inspector = users.findActiveUser(inspectorId).orElse(null);
    Drone drone = drones.findById(droneId).orElse(null);
    boolean qualifies =
        inspector != null
            && drone != null
            && inspector.isInspectorPartner()
            && inspector.isLicenseClassQualifiedForDrone(
                drone.hasKnownMtow(), drone.requiresClassBForSafety())
            && startAt != null
            && inspector.hasValidPilotLicense(DemoClock.now())
            && inspector.hasValidPilotLicense(startAt)
            && drone.isEligibleForAssignment(DemoClock.now())
            && drone.isEligibleForAssignment(startAt);
    return PartnerCandidateEvaluation.evaluate(
        inspectorId,
        droneId,
        inspector == null ? null : inspector.fullName(),
        inspector == null ? null : inspector.avatarUrl(),
        drone == null ? null : drone.getSerialNumber(),
        drone == null ? null : drone.getModel(),
        drone != null && !drone.getImageFileKeys().isEmpty(),
        inspector,
        drone,
        startAt,
        contractScheduleConflict,
        inspectionScheduleConflict,
        qualifies,
        asset,
        requiredFeatureCodes);
  }

  @Transactional(readOnly = true)
  public List<DroneFeatureOption> listActiveCapabilities() {
    if (featureConfigs == null) return List.of();
    return featureConfigs.findAllByIsActiveTrueOrderByDisplayOrderAscCreatedAtAsc().stream()
        .filter(config -> "CAPABILITY".equalsIgnoreCase(config.getCategory()))
        .map(DroneFeatureOption::from)
        .toList();
  }

  public void validateRequiredDroneFeatureCodes(List<String> codes) {
    if (codes == null || codes.isEmpty()) return;
    if (featureConfigs == null) {
      throw failure(
          HttpStatus.SERVICE_UNAVAILABLE,
          "CAPABILITY_CATALOG_UNAVAILABLE",
          "Drone capability catalog is unavailable");
    }
    java.util.Set<String> supported =
        featureConfigs.findAllByIsActiveTrueOrderByDisplayOrderAscCreatedAtAsc().stream()
            .filter(config -> "CAPABILITY".equalsIgnoreCase(config.getCategory()))
            .map(config -> config.getCode().toUpperCase(java.util.Locale.ROOT))
            .collect(java.util.stream.Collectors.toSet());
    List<String> unsupported =
        codes.stream()
            .filter(code -> code != null && !code.isBlank())
            .map(code -> code.trim().toUpperCase(java.util.Locale.ROOT))
            .filter(code -> !supported.contains(code))
            .distinct()
            .toList();
    if (!unsupported.isEmpty()) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "DRONE_CAPABILITY_INVALID",
          "Unsupported or inactive drone capabilities: " + String.join(", ", unsupported));
    }
  }

  @Transactional
  public UserAccess.ActiveUser lockEligibleInspector(UUID inspectorUserId, Instant at) {
    return users
        .findActiveUser(inspectorUserId)
        .filter(UserAccess.ActiveUser::isInspectorPartner)
        .filter(user -> user.hasValidPilotLicense(at))
        .orElseThrow(
            () ->
                failure(
                    HttpStatus.BAD_REQUEST,
                    INVALID_PARTNER_INSPECTOR,
                    "Partner Inspector is not active or has no valid pilot license"));
  }

  @Transactional
  public void lockEligibleDrone(UUID droneId, UUID inspectorUserId) {
    lockEligibleDrone(droneId, inspectorUserId, DemoClock.now());
  }

  @Transactional
  public Drone lockEligibleDrone(UUID droneId, UUID inspectorUserId, Instant at) {
    Instant checkTime = at != null ? at : DemoClock.now();
    UserAccess.ActiveUser inspector = lockEligibleInspector(inspectorUserId, checkTime);
    Drone drone =
        drones
            .findWithLockById(droneId)
            .filter(value -> inspectorUserId.equals(value.getInspectorOwnerId()))
            .filter(value -> value.isEligibleForAssignment(checkTime))
            .filter(Drone::hasKnownMtow)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.BAD_REQUEST,
                        INVALID_PARTNER_DRONE,
                        "Partner drone is not eligible or registration expires before the scheduled mission"));
    if (!inspector.isLicenseClassQualifiedForDrone(
        drone.hasKnownMtow(), drone.requiresClassBForSafety())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_CLASS_INSUFFICIENT",
          "Drone has MTOW >= 2 kg (Category 3+ under Decree 288/2025/ND-CP) and requires a Class B pilot license");
    }
    return drone;
  }

  @Transactional(readOnly = true)
  public boolean isEligibleInspector(UUID inspectorUserId, Instant at) {
    return users
        .findActiveUser(inspectorUserId)
        .filter(UserAccess.ActiveUser::isInspectorPartner)
        .filter(user -> user.hasValidPilotLicense(at))
        .isPresent();
  }

  @Transactional(readOnly = true)
  public boolean isEligibleInspectorForAllDates(
      UUID inspectorUserId, List<Instant> scheduledStarts) {
    if (scheduledStarts == null || scheduledStarts.isEmpty()) {
      return false;
    }
    UserAccess.ActiveUser inspector =
        users
            .findActiveUser(inspectorUserId)
            .filter(UserAccess.ActiveUser::isInspectorPartner)
            .orElse(null);
    return inspector != null && scheduledStarts.stream().allMatch(inspector::hasValidPilotLicense);
  }

  @Transactional(readOnly = true)
  public boolean isEligibleDrone(UUID droneId, UUID inspectorUserId) {
    return isEligibleDrone(droneId, inspectorUserId, DemoClock.now());
  }

  @Transactional(readOnly = true)
  public boolean isEligibleDrone(UUID droneId, UUID inspectorUserId, Instant at) {
    Instant checkTime = at != null ? at : DemoClock.now();
    UserAccess.ActiveUser inspector =
        users
            .findActiveUser(inspectorUserId)
            .filter(UserAccess.ActiveUser::isInspectorPartner)
            .filter(user -> user.hasValidPilotLicense(checkTime))
            .orElse(null);
    if (inspector == null) {
      return false;
    }
    return drones
        .findById(droneId)
        .filter(drone -> inspectorUserId.equals(drone.getInspectorOwnerId()))
        .filter(drone -> drone.isEligibleForAssignment(checkTime))
        .filter(Drone::hasKnownMtow)
        .filter(
            drone ->
                inspector.isLicenseClassQualifiedForDrone(
                    drone.hasKnownMtow(), drone.requiresClassBForSafety()))
        .isPresent();
  }

  @Transactional(readOnly = true)
  public boolean isEligibleDroneForAllDates(
      UUID droneId, UUID inspectorUserId, List<Instant> scheduledStarts) {
    if (scheduledStarts == null || scheduledStarts.isEmpty()) {
      return false;
    }
    Drone drone =
        drones
            .findById(droneId)
            .filter(value -> inspectorUserId.equals(value.getInspectorOwnerId()))
            .filter(value -> value.isEligibleForAssignment(DemoClock.now()))
            .filter(Drone::hasKnownMtow)
            .orElse(null);
    UserAccess.ActiveUser inspector =
        users
            .findActiveUser(inspectorUserId)
            .filter(UserAccess.ActiveUser::isInspectorPartner)
            .orElse(null);
    if (drone == null || inspector == null) {
      return false;
    }
    boolean droneClassQualified =
        inspector.isLicenseClassQualifiedForDrone(
            drone.hasKnownMtow(), drone.requiresClassBForSafety());
    if (!droneClassQualified) {
      return false;
    }
    return scheduledStarts.stream()
        .allMatch(
            start -> inspector.hasValidPilotLicense(start) && drone.isEligibleForAssignment(start));
  }

  @Transactional(readOnly = true)
  public UserAccess.ActiveUser requireEligibleInspector(UUID inspectorUserId) {
    return requireActivePartnerInspector(inspectorUserId);
  }

  @Transactional(readOnly = true)
  public Drone requireEligibleDrone(UUID droneId, UUID inspectorUserId) {
    UserAccess.ActiveUser inspector = requireActivePartnerInspector(inspectorUserId);
    Drone drone =
        drones
            .findById(droneId)
            .filter(value -> inspectorUserId.equals(value.getInspectorOwnerId()))
            .filter(value -> value.isEligibleForAssignment(DemoClock.now()))
            .filter(Drone::hasKnownMtow)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.BAD_REQUEST,
                        INVALID_PARTNER_DRONE,
                        "Partner drone is not eligible"));
    if (!inspector.isLicenseClassQualifiedForDrone(
        drone.hasKnownMtow(), drone.requiresClassBForSafety())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_CLASS_INSUFFICIENT",
          "Inspector license class must qualify for the drone MTOW.");
    }
    return drone;
  }

  private UserAccess.ActiveUser requireActivePartnerInspector(UUID inspectorUserId) {
    return users
        .findActiveUser(inspectorUserId)
        .filter(UserAccess.ActiveUser::isInspectorPartner)
        .filter(user -> user.hasValidPilotLicense(DemoClock.now()))
        .orElseThrow(
            () ->
                failure(
                    HttpStatus.BAD_REQUEST,
                    INVALID_PARTNER_INSPECTOR,
                    "User is not an active Inspector partner with a valid license"));
  }

  private void requireViewer(UUID actorId) {
    UserAccess.ActiveUser actor = users.findActiveUser(actorId).orElseThrow(this::forbidden);
    if (!actor.hasRole(Roles.MANAGER) && !actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
  }

  private void requireManager(UUID managerId) {
    UserAccess.ActiveUser actor = users.findActiveUser(managerId).orElseThrow(this::forbidden);
    if (!actor.hasRole(Roles.MANAGER)) {
      throw forbidden();
    }
  }

  Map<UUID, String> findDroneLabels(Collection<UUID> droneIds) {
    if (drones == null || droneIds == null || droneIds.isEmpty()) {
      return Map.of();
    }
    Map<UUID, String> labels = new HashMap<>();
    for (Drone drone : drones.findAllById(droneIds)) {
      String model = drone.getModel() == null ? "" : drone.getModel().trim();
      String serial = drone.getSerialNumber() == null ? "" : drone.getSerialNumber().trim();
      String label;
      if (!model.isEmpty() && !serial.isEmpty()) {
        label = model + " · " + serial;
      } else if (!model.isEmpty()) {
        label = model;
      } else {
        label = serial.isEmpty() ? null : serial;
      }
      if (label != null) {
        labels.put(drone.getId(), label);
      }
    }
    return labels;
  }

  private BusinessException forbidden() {
    return failure(
        HttpStatus.FORBIDDEN, "FORBIDDEN", "Only a Manager can manage partner resources");
  }

  private BusinessException droneNotFound() {
    return failure(HttpStatus.NOT_FOUND, "PARTNER_DRONE_NOT_FOUND", "Partner drone not found");
  }

  private static BusinessException failure(HttpStatus status, String code, String detail) {
    return new BusinessException(status, code, detail);
  }

  public record InspectorOption(
      UUID id, String fullName, Instant licenseExpiresAt, String avatarUrl) {}

  public record DroneOption(
      UUID id,
      UUID inspectorOwnerId,
      String serialNumber,
      String model,
      boolean hasImage,
      java.math.BigDecimal maxAltitudeMeters) {}

  public record DroneFeatureOption(
      String code,
      String nameVi,
      String nameEn,
      int displayOrder,
      boolean isActive,
      String category) {
    static DroneFeatureOption from(DroneFeatureConfig config) {
      return new DroneFeatureOption(
          config.getCode(),
          config.getNameVi(),
          config.getNameEn(),
          config.getDisplayOrder(),
          config.isActive(),
          config.getCategory());
    }
  }
}
