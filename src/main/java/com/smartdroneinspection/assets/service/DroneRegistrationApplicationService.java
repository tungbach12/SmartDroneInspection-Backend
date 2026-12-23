package com.smartdroneinspection.assets.service;

import com.smartdroneinspection.assets.api.dto.request.ReviewDroneRegistrationApplicationRequest;
import com.smartdroneinspection.assets.api.dto.request.SubmitDroneRegistrationApplicationRequest;
import com.smartdroneinspection.assets.api.dto.response.DroneRegistrationApplicationPageResponse;
import com.smartdroneinspection.assets.api.dto.response.DroneRegistrationApplicationResponse;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.DroneDocumentConfig;
import com.smartdroneinspection.assets.domain.DroneRegistrationApplication;
import com.smartdroneinspection.assets.domain.enums.DroneServiceability;
import com.smartdroneinspection.assets.events.DroneApplicationReviewedEvent;
import com.smartdroneinspection.assets.events.DroneApplicationSubmittedEvent;
import com.smartdroneinspection.assets.repository.DroneDocumentConfigRepository;
import com.smartdroneinspection.assets.repository.DroneRegistrationApplicationRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.assets.service.DroneEvidenceUploadService.EvidenceContent;
import com.smartdroneinspection.shared.exception.AuthException;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.shared.storage.EvidenceUploadValidator;
import com.smartdroneinspection.users.UserAccess;
import java.io.IOException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DroneRegistrationApplicationService {
  private static final Comparator<DroneRegistrationApplicationResponse> SUBMISSION_ORDER =
      Comparator.comparing(DroneRegistrationApplicationResponse::submittedAt)
          .thenComparing(DroneRegistrationApplicationResponse::id);

  private final DroneRegistrationApplicationRepository applications;
  private final DroneRepository drones;
  private final UserAccess userAccess;
  private final Optional<EvidenceObjectStore> objectStore;
  private final DroneEvidenceUploadService evidenceUploads;
  private final DroneDocumentConfigRepository documentConfigs;
  private ApplicationEventPublisher eventPublisher;

  @Autowired(required = false)
  public void setEventPublisher(ApplicationEventPublisher eventPublisher) {
    this.eventPublisher = eventPublisher;
  }

  public DroneRegistrationApplicationService(
      DroneRegistrationApplicationRepository applications,
      DroneRepository drones,
      UserAccess userAccess,
      Optional<EvidenceObjectStore> objectStore,
      DroneEvidenceUploadService evidenceUploads,
      DroneDocumentConfigRepository documentConfigs) {
    this.applications = applications;
    this.drones = drones;
    this.userAccess = userAccess;
    this.objectStore = objectStore;
    this.evidenceUploads = evidenceUploads;
    this.documentConfigs = documentConfigs;
  }

  private Map<String, String> resolveAndValidateDocuments(
      UUID inspectorId,
      SubmitDroneRegistrationApplicationRequest request,
      List<String> fallbackImageKeys) {
    Map<String, String> docMap =
        request.documentFiles() != null ? new HashMap<>(request.documentFiles()) : new HashMap<>();
    if (request.registrationFileKey() != null && !request.registrationFileKey().isBlank()) {
      docMap.putIfAbsent("REGISTRATION", request.registrationFileKey().trim());
    }
    if (request.ownershipFileKey() != null && !request.ownershipFileKey().isBlank()) {
      docMap.putIfAbsent("OWNERSHIP", request.ownershipFileKey().trim());
    }
    if (request.inspectionFileKey() != null && !request.inspectionFileKey().isBlank()) {
      docMap.putIfAbsent("INSPECTION", request.inspectionFileKey().trim());
    }

    // Dynamic validation: check required active configs
    List<DroneDocumentConfig> activeConfigs =
        documentConfigs.findAllByIsActiveTrueOrderByDisplayOrderAscCreatedAtAsc();
    if (activeConfigs.isEmpty()) {
      // Fallback: REGISTRATION and OWNERSHIP are mandatory
      if (!docMap.containsKey("REGISTRATION") || docMap.get("REGISTRATION").isBlank()) {
        throw new AuthException(
            HttpStatus.BAD_REQUEST,
            "MISSING_REQUIRED_DOCUMENT",
            "Missing required document: REGISTRATION");
      }
      if (!docMap.containsKey("OWNERSHIP") || docMap.get("OWNERSHIP").isBlank()) {
        throw new AuthException(
            HttpStatus.BAD_REQUEST,
            "MISSING_REQUIRED_DOCUMENT",
            "Missing required document: OWNERSHIP");
      }
    } else {
      for (DroneDocumentConfig config : activeConfigs) {
        if (config.isRequired()) {
          String key = docMap.get(config.getCode());
          if (key == null || key.isBlank()) {
            throw new AuthException(
                HttpStatus.BAD_REQUEST,
                "MISSING_REQUIRED_DOCUMENT",
                "Missing required document: "
                    + config.getTitleVi()
                    + " ("
                    + config.getCode()
                    + ")");
          }
        }
      }
    }

    // Validate ownership of all uploaded keys
    for (Map.Entry<String, String> entry : docMap.entrySet()) {
      if (entry.getValue() != null && !entry.getValue().isBlank()) {
        evidenceUploads.validateReference(inspectorId, entry.getKey(), entry.getValue());
      }
    }

    List<String> images = request.imageFileKeys();
    if (images == null || images.isEmpty()) {
      if (fallbackImageKeys == null || fallbackImageKeys.isEmpty()) {
        throw new AuthException(
            HttpStatus.BAD_REQUEST, "MISSING_DRONE_IMAGE", "At least one drone image is required.");
      }
    } else {
      for (String imgKey : images) {
        if (imgKey != null && !imgKey.isBlank()) {
          evidenceUploads.validateReference(inspectorId, "DRONE_IMAGE", imgKey);
        }
      }
    }

    return docMap;
  }

  @Transactional
  public DroneRegistrationApplicationResponse submit(
      UUID inspectorId,
      SubmitDroneRegistrationApplicationRequest request,
      String ip,
      String agent,
      String correlationId) {
    requireInspector(inspectorId);
    Map<String, String> docMap = resolveAndValidateDocuments(inspectorId, request, null);

    if (!request.registrationExpiresAt().isAfter(Instant.now())) {
      throw new AuthException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_EXPIRED",
          "Drone registration must be current.");
    }
    String serial = request.serialNumber().trim();
    if (applications.existsBySerialNumberIgnoreCaseAndStatus(serial, "PENDING")) {
      throw new AuthException(
          HttpStatus.CONFLICT,
          "DUPLICATE_SERIAL_NUMBER",
          "An application for this drone serial is already pending review.");
    }
    Optional<Drone> existingDroneOpt = drones.findBySerialNumberIgnoreCase(serial);
    UUID existingDroneId = null;
    if (existingDroneOpt.isPresent()) {
      Drone existingDrone = existingDroneOpt.get();
      if (!inspectorId.equals(existingDrone.getInspectorOwnerId())) {
        throw new AuthException(
            HttpStatus.CONFLICT,
            "DUPLICATE_SERIAL_NUMBER",
            "Drone serial is already registered by another organization or inspector.");
      }
      existingDroneId = existingDrone.getId();
    }
    var application =
        new DroneRegistrationApplication(
            inspectorId,
            serial,
            request.model(),
            request.manufacturer(),
            request.registrationNumber(),
            docMap.getOrDefault("REGISTRATION", request.registrationFileKey()),
            request.registrationExpiresAt(),
            docMap.getOrDefault("OWNERSHIP", request.ownershipFileKey()),
            docMap.get("INSPECTION"),
            docMap,
            request.maxWindResistanceMps(),
            request.maxAltitudeMeters(),
            request.opticalZoomLevel(),
            Boolean.TRUE.equals(request.hasThermalCamera()),
            Boolean.TRUE.equals(request.hasRtk()),
            request.imageFileKeys(),
            request.features());
    application.applyStructuredSpecs(
        request.mtowKg(), request.maxFlightTimeMinutes(), request.cameraSensor());
    if (existingDroneId != null) {
      application.linkExistingDrone(existingDroneId);
    }
    application = applications.saveAndFlush(application);
    userAccess.recordSecurityAudit(
        inspectorId,
        application.getId(),
        "DRONE_REGISTRATION_SUBMITTED",
        "SUCCESS",
        ip,
        agent,
        correlationId);
    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new DroneApplicationSubmittedEvent(
              application.getId(),
              application.getDroneId(),
              inspectorId,
              application.getModel(),
              application.getSerialNumber(),
              false,
              Instant.now()));
    }
    var inspector = userAccess.findActiveUser(inspectorId).orElse(null);
    return DroneRegistrationApplicationResponse.from(application, inspector);
  }

  @Transactional
  public DroneRegistrationApplicationResponse resubmit(
      UUID inspectorId,
      UUID applicationId,
      SubmitDroneRegistrationApplicationRequest request,
      String ip,
      String agent,
      String correlationId) {
    requireInspector(inspectorId);
    DroneRegistrationApplication application =
        applications.findById(applicationId).orElseThrow(this::notFound);
    if (!inspectorId.equals(application.getInspectorUserId())) {
      throw new AuthException(
          HttpStatus.FORBIDDEN,
          "NOT_APPLICATION_OWNER",
          "Only the submitting Inspector can resubmit this application.");
    }
    List<String> fallbackImages = application.getImageFileKeys();
    Map<String, String> docMap = resolveAndValidateDocuments(inspectorId, request, fallbackImages);
    List<String> finalImageKeys =
        (request.imageFileKeys() != null && !request.imageFileKeys().isEmpty())
            ? request.imageFileKeys()
            : fallbackImages;

    if (!request.registrationExpiresAt().isAfter(Instant.now())) {
      throw new AuthException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_EXPIRED",
          "Drone registration must be current.");
    }
    String serial = request.serialNumber().trim();
    if (application.getDroneId() != null) {
      if (!serial.equalsIgnoreCase(application.getSerialNumber())) {
        throw new AuthException(
            HttpStatus.BAD_REQUEST,
            "CANNOT_CHANGE_APPROVED_DRONE_SERIAL",
            "Serial number of an existing approved drone cannot be changed.");
      }
      Drone linked = drones.findById(application.getDroneId()).orElse(null);
      if (linked != null && linked.getServiceability() == DroneServiceability.RETIRED) {
        throw new AuthException(
            HttpStatus.CONFLICT, "DRONE_RETIRED", "Retired drones cannot renew registration.");
      }
    } else {
      if (drones.existsBySerialNumberIgnoreCase(serial)) {
        throw new AuthException(
            HttpStatus.CONFLICT, "DUPLICATE_SERIAL_NUMBER", "Drone serial is already registered.");
      }
      if (applications.existsBySerialNumberIgnoreCaseAndStatusAndIdNot(
          serial, "PENDING", applicationId)) {
        throw new AuthException(
            HttpStatus.CONFLICT,
            "DUPLICATE_SERIAL_NUMBER",
            "Drone serial is already registered or pending.");
      }
    }
    try {
      application.resubmit(
          serial,
          request.model(),
          request.manufacturer(),
          request.registrationNumber(),
          docMap.getOrDefault("REGISTRATION", request.registrationFileKey()),
          request.registrationExpiresAt(),
          docMap.getOrDefault("OWNERSHIP", request.ownershipFileKey()),
          docMap.get("INSPECTION"),
          docMap,
          request.maxWindResistanceMps(),
          request.maxAltitudeMeters(),
          request.opticalZoomLevel(),
          Boolean.TRUE.equals(request.hasThermalCamera()),
          Boolean.TRUE.equals(request.hasRtk()),
          finalImageKeys,
          request.features());
      application.applyStructuredSpecs(
          request.mtowKg(), request.maxFlightTimeMinutes(), request.cameraSensor());
    } catch (IllegalStateException ex) {
      throw new AuthException(HttpStatus.CONFLICT, "RESUBMIT_INVALID", ex.getMessage());
    }
    applications.saveAndFlush(application);
    userAccess.recordSecurityAudit(
        inspectorId,
        application.getId(),
        "DRONE_REGISTRATION_RESUBMITTED",
        "SUCCESS",
        ip,
        agent,
        correlationId);
    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new DroneApplicationSubmittedEvent(
              application.getId(),
              application.getDroneId(),
              inspectorId,
              application.getModel(),
              application.getSerialNumber(),
              true,
              Instant.now()));
    }
    var inspector = userAccess.findActiveUser(inspectorId).orElse(null);
    return reviewedOrResubmitted(application, inspector, null);
  }

  @Transactional(readOnly = true)
  public EvidenceContent openEvidence(UUID callerId, UUID applicationId, String type) {
    DroneRegistrationApplication application =
        applications.findById(applicationId).orElseThrow(this::notFound);
    if (!callerId.equals(application.getInspectorUserId())) {
      requireViewer(callerId);
    }
    String fileKey = null;
    if (type != null && type.startsWith("DRONE_IMAGE")) {
      int idx = 0;
      if (type.contains("_") && !type.equals("DRONE_IMAGE")) {
        try {
          idx = Integer.parseInt(type.substring(type.lastIndexOf('_') + 1));
        } catch (NumberFormatException ignored) {
        }
      }
      if (application.getImageFileKeys().size() > idx) {
        fileKey = application.getImageFileKeys().get(idx);
      }
    }
    if (fileKey == null && application.getDocumentFiles() != null) {
      fileKey = application.getDocumentFiles().get(type);
    }
    if (fileKey == null) {
      fileKey =
          switch (type == null ? "" : type) {
            case "REGISTRATION" -> application.getRegistrationFileKey();
            case "OWNERSHIP" -> application.getOwnershipFileKey();
            case "INSPECTION" -> application.getInspectionFileKey();
            default -> null;
          };
    }
    if (fileKey == null || !DroneEvidenceUploadService.isEvidenceKey(fileKey)) {
      throw new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Evidence document not found");
    }
    try {
      String extension = fileKey.substring(fileKey.lastIndexOf('.') + 1);
      return new EvidenceContent(
          EvidenceUploadValidator.contentType(extension),
          objectStore
              .orElseThrow(
                  () ->
                      new BusinessException(
                          HttpStatus.BAD_GATEWAY,
                          "STORAGE_UNAVAILABLE",
                          "Object storage is unavailable"))
              .open(fileKey));
    } catch (IOException ex) {
      throw new BusinessException(
          HttpStatus.BAD_GATEWAY, "STORAGE_UNAVAILABLE", "Object storage is unavailable");
    }
  }

  @Transactional(readOnly = true)
  public EvidenceContent openDroneImage(UUID callerId, UUID droneId, int index) {
    Drone drone =
        drones
            .findById(droneId)
            .orElseThrow(
                () -> new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Drone not found."));
    if (drone.getInspectorOwnerId() == null || !callerId.equals(drone.getInspectorOwnerId())) {
      requireViewer(callerId);
    }
    List<String> keys = drone.getImageFileKeys();
    if (keys.isEmpty() || index < 0 || index >= keys.size()) {
      throw new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Drone image not found.");
    }
    String fileKey = keys.get(index);
    if (!DroneEvidenceUploadService.isEvidenceKey(fileKey)) {
      throw new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Drone image not found.");
    }
    try {
      String extension = fileKey.substring(fileKey.lastIndexOf('.') + 1);
      return new EvidenceContent(
          EvidenceUploadValidator.contentType(extension),
          objectStore
              .orElseThrow(
                  () ->
                      new BusinessException(
                          HttpStatus.BAD_GATEWAY,
                          "STORAGE_UNAVAILABLE",
                          "Object storage is unavailable"))
              .open(fileKey));
    } catch (IOException ex) {
      throw new BusinessException(
          HttpStatus.BAD_GATEWAY, "STORAGE_UNAVAILABLE", "Object storage is unavailable");
    }
  }

  @Transactional(readOnly = true)
  public List<DroneRegistrationApplicationResponse> mine(UUID inspectorId) {
    requireInspector(inspectorId);
    var inspector = userAccess.findUser(inspectorId).orElse(null);
    var mine = applications.findAllByInspectorUserId(inspectorId);
    var submissions = submissionTimes(mine);
    return mine.stream()
        .map(
            app ->
                DroneRegistrationApplicationResponse.from(
                    app, inspector, null, submissions.get(app.getId())))
        .sorted(SUBMISSION_ORDER.reversed())
        .toList();
  }

  @Transactional(readOnly = true)
  public List<com.smartdroneinspection.assets.api.dto.response.InspectorDroneResponse>
      inspectorDrones(UUID inspectorId) {
    requireInspector(inspectorId);
    var inspector = userAccess.findUser(inspectorId).orElse(null);
    return drones.findAllByInspectorOwnerId(inspectorId).stream()
        .map(
            d ->
                com.smartdroneinspection.assets.api.dto.response.InspectorDroneResponse.from(
                    d, inspector))
        .toList();
  }

  @Transactional
  public com.smartdroneinspection.assets.api.dto.response.InspectorDroneResponse
      updateMyDroneServiceability(UUID inspectorId, UUID droneId, DroneServiceability target) {
    requireInspector(inspectorId);
    Drone drone =
        drones
            .findById(droneId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "DRONE_NOT_FOUND", "Drone not found"));
    if (!inspectorId.equals(drone.getInspectorOwnerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this drone");
    }
    if (drone.getServiceability() == DroneServiceability.SUSPENDED) {
      throw new BusinessException(
          HttpStatus.CONFLICT, "INVALID_STATE", "Suspended drones cannot change serviceability");
    }
    if (target == DroneServiceability.SUSPENDED) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "INVALID_STATE",
          "Inspectors cannot set drone status to SUSPENDED");
    }
    drone.updateInspectorServiceability(target);
    Drone saved = drones.saveAndFlush(drone);
    var inspector = userAccess.findUser(inspectorId).orElse(null);
    return com.smartdroneinspection.assets.api.dto.response.InspectorDroneResponse.from(
        saved, inspector);
  }

  @Transactional
  public void deleteMyDrone(UUID inspectorId, UUID droneId) {
    requireInspector(inspectorId);
    Drone drone =
        drones
            .findById(droneId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "DRONE_NOT_FOUND", "Drone not found"));
    if (!inspectorId.equals(drone.getInspectorOwnerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this drone");
    }
    if (drone.getServiceability() != DroneServiceability.RETIRED) {
      drone.changeServiceability(DroneServiceability.RETIRED);
      drones.saveAndFlush(drone);
    }
  }

  @Transactional(readOnly = true)
  public List<DroneRegistrationApplicationResponse> pending(UUID reviewerId) {
    requireViewer(reviewerId);
    return reviewResponses(applications.findAllByStatusOrderByCreatedAtAsc("PENDING")).stream()
        .sorted(SUBMISSION_ORDER.reversed())
        .toList();
  }

  @Transactional(readOnly = true)
  public List<DroneRegistrationApplicationResponse> history(UUID reviewerId) {
    requireViewer(reviewerId);
    return reviewResponses(
        applications.findAllByStatusInOrderByReviewedAtDesc(List.of("APPROVED", "REJECTED")));
  }

  @Transactional(readOnly = true)
  public DroneRegistrationApplicationPageResponse listForReview(
      UUID reviewerId,
      int page,
      int pageSize,
      String status,
      String tier,
      String search,
      String sort) {
    requireViewer(reviewerId);
    int safePage = Math.max(page, 1);
    int safePageSize = Math.min(Math.max(pageSize, 1), 100);
    String statusFilter = normalizeFilter(status, "ALL");
    String tierFilter = normalizeFilter(tier, "ALL");
    String sortMode = normalizeFilter(sort, "NEWEST");
    String query =
        search != null && !search.isBlank() ? search.trim().toLowerCase(Locale.ROOT) : null;

    List<DroneRegistrationApplicationResponse> allResponses =
        reviewResponses(applications.findAll());

    long pendingCount =
        allResponses.stream().filter(item -> "PENDING".equalsIgnoreCase(item.status())).count();
    long approvedCount =
        allResponses.stream().filter(item -> "APPROVED".equalsIgnoreCase(item.status())).count();
    long rejectedCount =
        allResponses.stream().filter(item -> "REJECTED".equalsIgnoreCase(item.status())).count();

    Comparator<DroneRegistrationApplicationResponse> comparator =
        switch (sortMode) {
          case "OLDEST" -> SUBMISSION_ORDER;
          case "NAME_ASC" ->
              Comparator.comparing(
                  (DroneRegistrationApplicationResponse item) ->
                      item.model() != null ? item.model() : "",
                  String.CASE_INSENSITIVE_ORDER);
          default -> SUBMISSION_ORDER.reversed();
        };

    List<DroneRegistrationApplicationResponse> filtered =
        allResponses.stream()
            .filter(
                item -> "ALL".equals(statusFilter) || statusFilter.equalsIgnoreCase(item.status()))
            .filter(item -> matchesReviewTier(item, tierFilter))
            .filter(item -> matchesReviewSearch(item, query))
            .sorted(comparator)
            .toList();

    long totalCount = filtered.size();
    int totalPages = totalCount == 0 ? 0 : (int) Math.ceil((double) totalCount / safePageSize);
    int fromIndex = Math.min((safePage - 1) * safePageSize, filtered.size());
    int toIndex = Math.min(fromIndex + safePageSize, filtered.size());
    return new DroneRegistrationApplicationPageResponse(
        filtered.subList(fromIndex, toIndex),
        safePage,
        safePageSize,
        totalCount,
        totalPages,
        allResponses.size(),
        pendingCount,
        approvedCount,
        rejectedCount);
  }

  private static String normalizeFilter(String value, String fallback) {
    return value == null || value.isBlank() ? fallback : value.trim().toUpperCase(Locale.ROOT);
  }

  private static boolean matchesReviewTier(
      DroneRegistrationApplicationResponse item, String tierFilter) {
    if ("ALL".equals(tierFilter)) {
      return true;
    }
    boolean requiresClassB =
        requiresClassBLegalCategory(item.legalCategory(), item.mtowKg(), item.model());
    return switch (tierFilter) {
      case "CLASS_A" -> !requiresClassB;
      case "CLASS_B_REQUIRED" -> requiresClassB;
      case "LICENSE_MISMATCH" ->
          requiresClassB && "CLASS_A".equalsIgnoreCase(item.inspectorPilotLicenseClass());
      default -> true;
    };
  }

  private static boolean requiresClassBLegalCategory(
      String legalCategory, java.math.BigDecimal mtowKg, String model) {
    if (mtowKg != null && mtowKg.compareTo(java.math.BigDecimal.ZERO) > 0) {
      return mtowKg.doubleValue() >= 2.0;
    }
    if ("CATEGORY_1".equals(legalCategory) || "CATEGORY_2".equals(legalCategory)) {
      return false;
    }
    if ("CATEGORY_3".equals(legalCategory)
        || "CATEGORY_4".equals(legalCategory)
        || "CATEGORY_5".equals(legalCategory)) {
      return true;
    }
    String text = model == null ? "" : model.toLowerCase(Locale.ROOT);
    return text.contains("matrice")
        || text.contains("m300")
        || text.contains("m350")
        || text.contains("m30")
        || text.contains("inspire")
        || text.contains("agras");
  }

  private static boolean matchesReviewSearch(
      DroneRegistrationApplicationResponse item, String query) {
    if (query == null) {
      return true;
    }
    return containsIgnoreCase(item.model(), query)
        || containsIgnoreCase(item.serialNumber(), query)
        || containsIgnoreCase(item.registrationNumber(), query)
        || containsIgnoreCase(item.manufacturer(), query)
        || containsIgnoreCase(item.inspectorFullName(), query)
        || containsIgnoreCase(item.inspectorEmail(), query);
  }

  private static boolean containsIgnoreCase(String value, String needle) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
  }

  @Transactional
  public DroneRegistrationApplicationResponse approve(
      UUID reviewerId, UUID applicationId, String ip, String agent, String correlationId) {
    requireReviewer(reviewerId);
    DroneRegistrationApplication application = requirePending(applicationId);
    requireInspector(application.getInspectorUserId());
    if (!application.getRegistrationExpiresAt().isAfter(Instant.now())) {
      throw new AuthException(
          HttpStatus.CONFLICT,
          "DRONE_REGISTRATION_EXPIRED",
          "Drone registration expired before approval.");
    }
    Drone drone;
    if (application.getDroneId() != null) {
      drone = drones.findById(application.getDroneId()).orElse(null);
      if (drone != null) {
        if (drone.getServiceability() == DroneServiceability.RETIRED) {
          throw new AuthException(
              HttpStatus.CONFLICT, "DRONE_RETIRED", "Retired drones cannot renew registration.");
        }
        drone.renewRegistration(
            application.getModel(),
            application.getManufacturer(),
            application.getRegistrationNumber(),
            application.getRegistrationFileKey(),
            application.getRegistrationExpiresAt());
        drone.applyCapabilitiesAndDocuments(
            application.getMaxWindResistanceMps(),
            application.getMaxAltitudeMeters(),
            application.getOpticalZoomLevel(),
            application.isHasThermalCamera(),
            application.isHasRtk(),
            application.getDocumentFiles(),
            application.getImageFileKeys(),
            application.getFeatures());
        drone.applyStructuredSpecs(
            application.getMtowKg(),
            application.getMaxFlightTimeMinutes(),
            application.getCameraSensor());
        drone = drones.saveAndFlush(drone);
      } else {
        drone =
            Drone.createInspectorOwned(
                application.getInspectorUserId(),
                application.getSerialNumber(),
                application.getModel(),
                application.getManufacturer(),
                application.getRegistrationNumber(),
                application.getRegistrationFileKey(),
                application.getRegistrationExpiresAt());
        drone.applyCapabilitiesAndDocuments(
            application.getMaxWindResistanceMps(),
            application.getMaxAltitudeMeters(),
            application.getOpticalZoomLevel(),
            application.isHasThermalCamera(),
            application.isHasRtk(),
            application.getDocumentFiles(),
            application.getImageFileKeys(),
            application.getFeatures());
        drone.applyStructuredSpecs(
            application.getMtowKg(),
            application.getMaxFlightTimeMinutes(),
            application.getCameraSensor());
        drone = drones.saveAndFlush(drone);
      }
    } else {
      if (drones.existsBySerialNumberIgnoreCase(application.getSerialNumber())) {
        throw new AuthException(
            HttpStatus.CONFLICT, "DUPLICATE_SERIAL_NUMBER", "Drone serial is already registered.");
      }
      drone =
          Drone.createInspectorOwned(
              application.getInspectorUserId(),
              application.getSerialNumber(),
              application.getModel(),
              application.getManufacturer(),
              application.getRegistrationNumber(),
              application.getRegistrationFileKey(),
              application.getRegistrationExpiresAt());
      drone.applyCapabilitiesAndDocuments(
          application.getMaxWindResistanceMps(),
          application.getMaxAltitudeMeters(),
          application.getOpticalZoomLevel(),
          application.isHasThermalCamera(),
          application.isHasRtk(),
          application.getDocumentFiles(),
          application.getImageFileKeys(),
          application.getFeatures());
      drone.applyStructuredSpecs(
          application.getMtowKg(),
          application.getMaxFlightTimeMinutes(),
          application.getCameraSensor());
      drone = drones.saveAndFlush(drone);
    }
    application.approve(reviewerId, drone.getId());
    applications.saveAndFlush(application);
    userAccess.recordSecurityAudit(
        reviewerId,
        application.getId(),
        "DRONE_REGISTRATION_APPROVED",
        "SUCCESS",
        ip,
        agent,
        correlationId);
    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new DroneApplicationReviewedEvent(
              application.getId(),
              drone.getId(),
              application.getInspectorUserId(),
              application.getModel(),
              application.getSerialNumber(),
              true,
              null,
              Instant.now()));
    }
    var inspector = userAccess.findUser(application.getInspectorUserId()).orElse(null);
    var reviewer = userAccess.findUser(reviewerId).orElse(null);
    return reviewedOrResubmitted(application, inspector, reviewer);
  }

  @Transactional
  public DroneRegistrationApplicationResponse reject(
      UUID reviewerId,
      UUID applicationId,
      ReviewDroneRegistrationApplicationRequest body,
      String ip,
      String agent,
      String correlationId) {
    requireReviewer(reviewerId);
    DroneRegistrationApplication application = requirePending(applicationId);
    String trimmedNote = body.reviewNote().trim();
    application.reject(reviewerId, trimmedNote);
    applications.saveAndFlush(application);
    userAccess.recordSecurityAudit(
        reviewerId,
        application.getId(),
        "DRONE_REGISTRATION_REJECTED",
        "SUCCESS",
        ip,
        agent,
        correlationId);
    if (eventPublisher != null) {
      eventPublisher.publishEvent(
          new DroneApplicationReviewedEvent(
              application.getId(),
              application.getDroneId(),
              application.getInspectorUserId(),
              application.getModel(),
              application.getSerialNumber(),
              false,
              trimmedNote,
              Instant.now()));
    }
    var inspector = userAccess.findUser(application.getInspectorUserId()).orElse(null);
    var reviewer = userAccess.findUser(reviewerId).orElse(null);
    return reviewedOrResubmitted(application, inspector, reviewer);
  }

  private Map<UUID, Instant> submissionTimes(List<DroneRegistrationApplication> rows) {
    // Renewals and corrections reuse the original application and its immutable creation time.
    Map<UUID, Instant> times = new HashMap<>();
    for (var app : rows) {
      times.put(app.getId(), app.getCreatedAt());
    }
    if (!times.isEmpty()) {
      for (var entry : applications.latestResubmissions(List.copyOf(times.keySet()))) {
        times.put(entry.applicationId(), entry.submittedAt());
      }
    }
    return times;
  }

  private DroneRegistrationApplicationResponse reviewedOrResubmitted(
      DroneRegistrationApplication app,
      UserAccess.ActiveUser inspector,
      UserAccess.ActiveUser reviewer) {
    return DroneRegistrationApplicationResponse.from(
        app, inspector, reviewer, submissionTimes(List.of(app)).get(app.getId()));
  }

  private List<DroneRegistrationApplicationResponse> reviewResponses(
      List<DroneRegistrationApplication> rows) {
    var submissions = submissionTimes(rows);
    Map<UUID, UserAccess.ActiveUser> userCache = new HashMap<>();
    return rows.stream()
        .map(
            app -> {
              var inspector =
                  userCache.computeIfAbsent(
                      app.getInspectorUserId(), id -> userAccess.findUser(id).orElse(null));
              var reviewer =
                  app.getReviewedByUserId() == null
                      ? null
                      : userCache.computeIfAbsent(
                          app.getReviewedByUserId(), id -> userAccess.findUser(id).orElse(null));
              return DroneRegistrationApplicationResponse.from(
                  app, inspector, reviewer, submissions.get(app.getId()));
            })
        .toList();
  }

  private void requireInspector(UUID inspectorId) {
    UserAccess.ActiveUser actor =
        userAccess
            .findActiveUser(inspectorId)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.FORBIDDEN,
                        "INSPECTOR_PARTNER_REQUIRED",
                        "An active Inspector partner is required."));
    if (!actor.isInspectorPartner()) {
      throw new AuthException(
          HttpStatus.FORBIDDEN,
          "INSPECTOR_PARTNER_REQUIRED",
          "An active Inspector partner is required.");
    }
  }

  private void requireViewer(UUID viewerId) {
    UserAccess.ActiveUser actor =
        userAccess
            .findActiveUser(viewerId)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.FORBIDDEN,
                        "REVIEWER_REQUIRED",
                        "Platform Reviewer access is required."));
    if (!actor.hasRole("ADMIN") && !actor.hasRole("MANAGER")) {
      throw new AuthException(
          HttpStatus.FORBIDDEN, "REVIEWER_REQUIRED", "Platform Reviewer access is required.");
    }
  }

  private void requireReviewer(UUID reviewerId) {
    UserAccess.ActiveUser manager =
        userAccess
            .findActiveUser(reviewerId)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.FORBIDDEN,
                        "REVIEWER_REQUIRED",
                        "Manager review access is required."));
    if (!manager.hasRole("MANAGER")) {
      throw new AuthException(
          HttpStatus.FORBIDDEN, "REVIEWER_REQUIRED", "Manager review access is required.");
    }
  }

  private DroneRegistrationApplication requirePending(UUID applicationId) {
    return applications
        .findByIdAndStatus(applicationId, "PENDING")
        .orElseThrow(
            () ->
                new AuthException(
                    HttpStatus.NOT_FOUND,
                    "APPLICATION_NOT_FOUND",
                    "Application not found or not pending review."));
  }

  private BusinessException notFound() {
    return new BusinessException(
        HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Drone registration application not found.");
  }
}
