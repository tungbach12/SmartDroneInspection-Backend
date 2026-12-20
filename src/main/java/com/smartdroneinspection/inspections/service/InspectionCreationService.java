package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetDocument;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.InspectionItem;
import com.smartdroneinspection.assets.domain.enums.AssetStatus;
import com.smartdroneinspection.assets.domain.enums.DroneServiceability;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.assets.repository.InspectionItemRepository;
import com.smartdroneinspection.inspections.api.dto.request.CreateInspectionRequest;
import com.smartdroneinspection.inspections.api.dto.request.CreateReinspectionRequest;
import com.smartdroneinspection.inspections.api.dto.response.InspectionResponse;
import com.smartdroneinspection.inspections.api.dto.response.InspectionScheduleAvailabilityResponse;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.Finding;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.InspectionReport;
import com.smartdroneinspection.inspections.domain.InspectorReliabilityEvent;
import com.smartdroneinspection.inspections.domain.InspectorReliabilityEvent.EventType;
import com.smartdroneinspection.inspections.domain.enums.AssignmentStatus;
import com.smartdroneinspection.inspections.domain.enums.FindingStatus;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.domain.enums.ReportStatus;
import com.smartdroneinspection.inspections.events.FlightPermitSubmittedEvent;
import com.smartdroneinspection.inspections.events.InspectionAcceptedEvent;
import com.smartdroneinspection.inspections.events.InspectionAssignedEvent;
import com.smartdroneinspection.inspections.events.InspectionAssignmentRevokedEvent;
import com.smartdroneinspection.inspections.events.InspectionCancelledEvent;
import com.smartdroneinspection.inspections.events.InspectionDeclinedEvent;
import com.smartdroneinspection.inspections.events.InspectionRescheduledEvent;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.FindingRepository;
import com.smartdroneinspection.inspections.repository.InspectionReportRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.repository.InspectorRatingRepository;
import com.smartdroneinspection.inspections.repository.InspectorReliabilityEventRepository;
import com.smartdroneinspection.inspections.spi.InspectionItemRequirement;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.api.InspectionContractSyncPort;
import com.smartdroneinspection.shared.api.InspectionReassignCandidatePort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.shared.storage.ImageCompressionSupport;
import com.smartdroneinspection.users.UserAccess;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InspectionCreationService {

  private final InspectionRepository inspections;
  private final AssetRepository assets;
  private final DroneRepository drones;
  private final UserAccess userAccess;
  private final Optional<EvidenceObjectStore> objectStore;
  private com.smartdroneinspection.inspections.repository.EvidenceRepository quotaEvidence;
  private InspectionItemRepository catalogItems;

  @Autowired
  void setQuotaEvidence(
      com.smartdroneinspection.inspections.repository.EvidenceRepository repository) {
    quotaEvidence = repository;
  }

  @Autowired
  void setCatalogItems(InspectionItemRepository repository) {
    catalogItems = repository;
  }

  private final ApplicationEventPublisher eventPublisher;
  private final ObjectProvider<FieldSessionRepository> sessionsProvider;
  private final ObjectProvider<InspectorReliabilityEventRepository> reliabilityProvider;
  private final ObjectProvider<InspectionContractSyncPort> contractSyncProvider;
  private final ObjectProvider<InspectionReassignCandidatePort> reassignCandidatesProvider;
  private final ObjectProvider<FindingRepository> findingsProvider;
  private final ObjectProvider<ReinspectionVerificationService> reinspectionVerificationsProvider;
  private final ObjectProvider<InspectorRatingRepository> ratingsProvider;
  private final ObjectProvider<InspectionReportRepository> reportsProvider;

  public InspectionCreationService(
      InspectionRepository inspections,
      AssetRepository assets,
      DroneRepository drones,
      UserAccess userAccess,
      Optional<EvidenceObjectStore> objectStore,
      ApplicationEventPublisher eventPublisher) {
    this(
        inspections,
        assets,
        drones,
        userAccess,
        objectStore,
        eventPublisher,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  public InspectionCreationService(
      InspectionRepository inspections,
      AssetRepository assets,
      DroneRepository drones,
      UserAccess userAccess,
      Optional<EvidenceObjectStore> objectStore,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<FieldSessionRepository> sessionsProvider,
      ObjectProvider<InspectorReliabilityEventRepository> reliabilityProvider,
      ObjectProvider<InspectionContractSyncPort> contractSyncProvider,
      ObjectProvider<InspectionReassignCandidatePort> reassignCandidatesProvider) {
    this(
        inspections,
        assets,
        drones,
        userAccess,
        objectStore,
        eventPublisher,
        sessionsProvider,
        reliabilityProvider,
        contractSyncProvider,
        reassignCandidatesProvider,
        null,
        null,
        null,
        null);
  }

  public InspectionCreationService(
      InspectionRepository inspections,
      AssetRepository assets,
      DroneRepository drones,
      UserAccess userAccess,
      Optional<EvidenceObjectStore> objectStore,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<FieldSessionRepository> sessionsProvider,
      ObjectProvider<InspectorReliabilityEventRepository> reliabilityProvider,
      ObjectProvider<InspectionContractSyncPort> contractSyncProvider,
      ObjectProvider<InspectionReassignCandidatePort> reassignCandidatesProvider,
      ObjectProvider<FindingRepository> findingsProvider,
      ObjectProvider<ReinspectionVerificationService> reinspectionVerificationsProvider) {
    this(
        inspections,
        assets,
        drones,
        userAccess,
        objectStore,
        eventPublisher,
        sessionsProvider,
        reliabilityProvider,
        contractSyncProvider,
        reassignCandidatesProvider,
        findingsProvider,
        reinspectionVerificationsProvider,
        null,
        null);
  }

  public InspectionCreationService(
      InspectionRepository inspections,
      AssetRepository assets,
      DroneRepository drones,
      UserAccess userAccess,
      Optional<EvidenceObjectStore> objectStore,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<FieldSessionRepository> sessionsProvider,
      ObjectProvider<InspectorReliabilityEventRepository> reliabilityProvider,
      ObjectProvider<InspectionContractSyncPort> contractSyncProvider,
      ObjectProvider<InspectionReassignCandidatePort> reassignCandidatesProvider,
      ObjectProvider<FindingRepository> findingsProvider,
      ObjectProvider<ReinspectionVerificationService> reinspectionVerificationsProvider,
      ObjectProvider<InspectorRatingRepository> ratingsProvider) {
    this(
        inspections,
        assets,
        drones,
        userAccess,
        objectStore,
        eventPublisher,
        sessionsProvider,
        reliabilityProvider,
        contractSyncProvider,
        reassignCandidatesProvider,
        findingsProvider,
        reinspectionVerificationsProvider,
        ratingsProvider,
        null);
  }

  @Autowired
  public InspectionCreationService(
      InspectionRepository inspections,
      AssetRepository assets,
      DroneRepository drones,
      UserAccess userAccess,
      Optional<EvidenceObjectStore> objectStore,
      ApplicationEventPublisher eventPublisher,
      ObjectProvider<FieldSessionRepository> sessionsProvider,
      ObjectProvider<InspectorReliabilityEventRepository> reliabilityProvider,
      ObjectProvider<InspectionContractSyncPort> contractSyncProvider,
      ObjectProvider<InspectionReassignCandidatePort> reassignCandidatesProvider,
      ObjectProvider<FindingRepository> findingsProvider,
      ObjectProvider<ReinspectionVerificationService> reinspectionVerificationsProvider,
      ObjectProvider<InspectorRatingRepository> ratingsProvider,
      ObjectProvider<InspectionReportRepository> reportsProvider) {
    this.inspections = inspections;
    this.assets = assets;
    this.drones = drones;
    this.userAccess = userAccess;
    this.objectStore = objectStore;
    this.eventPublisher = eventPublisher;
    this.sessionsProvider = sessionsProvider;
    this.reliabilityProvider = reliabilityProvider;
    this.contractSyncProvider = contractSyncProvider;
    this.reassignCandidatesProvider = reassignCandidatesProvider;
    this.findingsProvider = findingsProvider;
    this.reinspectionVerificationsProvider = reinspectionVerificationsProvider;
    this.ratingsProvider = ratingsProvider;
    this.reportsProvider = reportsProvider;
  }

  @Transactional
  public InspectionResponse create(UUID actorId, CreateInspectionRequest request) {
    UserAccess.ActiveUser actor = requireOrgAdmin(actorId);
    UUID ownerCustomerId = actor.ownerCustomerId();

    Asset asset =
        assets
            .findByIdAndOwnerCustomerId(request.assetId(), ownerCustomerId)
            .orElseThrow(
                () -> new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Asset not found"));

    if (asset.getStatus() == AssetStatus.RETIRED) {
      throw new BusinessException(
          HttpStatus.CONFLICT, "INVALID_STATE", "Cannot create an inspection for a retired asset.");
    }

    if (request.plannedStartAt() == null
        || request.plannedEndAt() == null
        || !request.plannedEndAt().isAfter(request.plannedStartAt())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DATES", "Planned end must be after planned start.");
    }

    UserAccess.ActiveUser inspector =
        userAccess
            .findActiveUser(request.inspectorId())
            .filter(u -> u.hasRole(Roles.INSPECTOR))
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_INSPECTOR",
                        "Assigned inspector must be an active inspector."));

    if (inspector.pilotLicenseExpiresAt() != null
        && !inspector.pilotLicenseExpiresAt().isAfter(request.plannedStartAt())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_EXPIRED",
          "Assigned inspector's pilot license expires before the planned inspection start time.");
    }

    if (!inspector.hasValidPilotLicense(request.plannedStartAt())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_INVALID",
          "Assigned inspector must have a current license and uploaded license scan at the planned start time.");
    }

    Drone drone =
        drones
            .findWithLockByIdAndOwnerCustomerId(request.droneId(), ownerCustomerId)
            .filter(d -> d.getServiceability() == DroneServiceability.ACTIVE)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_DRONE",
                        "Assigned drone must be active and owned by the customer."));

    if (drone.getRegistrationExpiresAt() != null
        && !drone.getRegistrationExpiresAt().isAfter(request.plannedStartAt())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_EXPIRED",
          "Assigned drone registration expires before the planned inspection start time.");
    }

    if (!drone.hasCurrentRegistration(request.plannedStartAt()) || !drone.hasKnownMtow()) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_INVALID",
          "Assigned drone must have current registration evidence and known MTOW at the planned start time.");
    }

    if (!inspector.isLicenseClassQualifiedForDrone(
        drone.hasKnownMtow(), drone.requiresClassBForSafety())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_CLASS_INSUFFICIENT",
          "Assigned drone has MTOW >= 2 kg (Category 3+ under Decree 288/2025/ND-CP) and requires a Class B pilot license.");
    }

    if (inspections.hasScheduleConflictByOwner(
        ownerCustomerId,
        inspector.id(),
        drone.getId(),
        request.plannedStartAt(),
        request.plannedEndAt())) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SCHEDULE_CONFLICT",
          "The assigned inspector or drone has a schedule conflict with another active inspection in this window.");
    }

    Inspection inspection =
        new Inspection(
            actor.ownerCustomerId(),
            asset.getId(),
            inspector.id(),
            drone.getId(),
            request.plannedStartAt(),
            request.plannedEndAt());
    inspection.markCustomerOwned(actorId);
    inspection.markPendingAcceptance();
    applyCatalogItemRequirements(inspection, asset);

    Inspection saved = inspections.saveAndFlush(inspection);

    eventPublisher.publishEvent(
        new InspectionAssignedEvent(
            saved.getId(),
            saved.getOwnerCustomerId(),
            saved.getInspectorId(),
            saved.getPlannedStartAt()));

    return toResponse(saved, asset);
  }

  @Transactional
  public InspectionResponse createQuickReinspection(
      UUID actorId, UUID sourceInspectionId, CreateReinspectionRequest request) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    boolean isManager = actor.hasRole(Roles.MANAGER);
    boolean isCustomer = actor.hasRole(Roles.CUSTOMER);
    if (!isManager && !isCustomer) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Only the owning customer or a manager can create a re-inspection.");
    }

    Inspection source =
        isManager
            ? inspections
                .findById(sourceInspectionId)
                .orElseThrow(
                    () ->
                        new BusinessException(
                            HttpStatus.NOT_FOUND, "NOT_FOUND", "Source inspection not found."))
            : inspections
                .findByIdAndOwnerCustomerId(sourceInspectionId, actor.ownerCustomerId())
                .orElseThrow(
                    () ->
                        new BusinessException(
                            HttpStatus.NOT_FOUND, "NOT_FOUND", "Source inspection not found."));

    if (source.getStatus() != InspectionStatus.COMPLETED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "INSPECTION_STATE_CONFLICT",
          "Publish the source inspection report before creating a re-inspection.");
    }

    FindingRepository findingRepo =
        findingsProvider != null ? findingsProvider.getIfAvailable() : null;
    if (findingRepo != null) {
      List<Finding> confirmedFindings =
          findingRepo.findByInspectionIdOrderByCreatedAtAsc(source.getId()).stream()
              .filter(f -> f.getStatus() == FindingStatus.CONFIRMED && !f.isDeleted())
              .toList();
      if (confirmedFindings.isEmpty()) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "NO_CONFIRMED_FINDINGS",
            "At least one confirmed defect is required to schedule a re-inspection.");
      }
    }

    UUID reqInspectorId = request != null ? request.inspectorId() : null;
    UUID reqDroneId = request != null ? request.droneId() : null;
    if ((reqInspectorId != null || reqDroneId != null) && !isManager) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Only managers can override partner inspector or drone assignment.");
    }
    if ((reqInspectorId != null) != (reqDroneId != null)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "ASSIGNMENT_PAIR_INVALID",
          "Both inspectorId and droneId must be supplied when overriding crew.");
    }

    Instant plannedStartAt =
        request != null && request.plannedStartAt() != null
            ? request.plannedStartAt()
            : DemoClock.now().plusSeconds(3600);
    Instant plannedEndAt =
        request != null && request.plannedEndAt() != null
            ? request.plannedEndAt()
            : plannedStartAt.plusSeconds(7200);
    if (!plannedEndAt.isAfter(plannedStartAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DATES", "Planned end must be after planned start.");
    }

    UUID targetInspectorId = reqInspectorId != null ? reqInspectorId : source.getInspectorId();
    UUID targetDroneId = reqDroneId != null ? reqDroneId : source.getDroneId();

    UserAccess.ActiveUser inspector = null;
    if (targetInspectorId != null) {
      inspector =
          userAccess
              .findActiveUser(targetInspectorId)
              .filter(u -> u.hasRole(Roles.INSPECTOR))
              .filter(u -> u.hasValidPilotLicense(plannedStartAt))
              .orElseThrow(
                  () ->
                      new BusinessException(
                          HttpStatus.BAD_REQUEST,
                          "INVALID_INSPECTOR",
                          "Assigned inspector must be active with a valid pilot license."));
    }

    boolean usePartnerPool = reqDroneId != null || source.isPartnerAssignment();
    if (targetDroneId != null) {
      Drone drone =
          (usePartnerPool
                  ? drones.findWithLockById(targetDroneId)
                  : drones.findWithLockByIdAndOwnerCustomerId(
                      targetDroneId, source.getOwnerCustomerId()))
              .filter(d -> d.getServiceability() == DroneServiceability.ACTIVE)
              .orElseThrow(
                  () ->
                      new BusinessException(
                          HttpStatus.BAD_REQUEST,
                          "INVALID_DRONE",
                          "Assigned drone must be active and registered."));
      if (!drone.hasCurrentRegistration(plannedStartAt) || !drone.hasKnownMtow()) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "DRONE_REGISTRATION_INVALID",
            "Assigned drone must have current registration and known MTOW at planned start.");
      }
      if (inspector != null
          && !inspector.isLicenseClassQualifiedForDrone(
              drone.hasKnownMtow(), drone.requiresClassBForSafety())) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "PILOT_LICENSE_CLASS_INSUFFICIENT",
            "Assigned inspector pilot license class does not qualify for drone MTOW.");
      }
    }

    // MF2 request creation and dispatch also hold this asset lock through their writes.
    Asset asset =
        assets
            .findWithLockById(source.getAssetId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Source asset not found."));
    if (asset.getStatus() == AssetStatus.RETIRED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "INVALID_STATE",
          "Cannot schedule a re-inspection for a retired asset.");
    }
    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    if (inspections.existsOpenReinspectionForSource(source.getId())
        || (syncPort != null
            && syncPort.hasActiveReinspectionRequest(
                source.getOwnerCustomerId(), asset.getId(), source.getId()))) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "REINSPECTION_ALREADY_OPEN",
          "An active re-inspection already exists for this source inspection.");
    }

    if (targetDroneId != null) {
      boolean conflict =
          usePartnerPool
              ? inspections.hasPlatformPartnerScheduleConflict(
                  targetInspectorId, targetDroneId, plannedStartAt, plannedEndAt)
              : inspections.hasScheduleConflictByOwner(
                  source.getOwnerCustomerId(),
                  targetInspectorId,
                  targetDroneId,
                  plannedStartAt,
                  plannedEndAt);
      if (conflict) {
        throw new BusinessException(
            HttpStatus.CONFLICT,
            "SCHEDULE_CONFLICT",
            "Selected inspector or drone has a schedule conflict during this window.");
      }
    }

    Inspection reinspection =
        Inspection.createReinspection(
            source.getOwnerCustomerId(),
            asset.getId(),
            targetInspectorId,
            targetDroneId,
            plannedStartAt,
            plannedEndAt,
            source.getId());
    if (reqInspectorId != null && !reqInspectorId.equals(source.getInspectorId())) {
      reinspection.markPendingAcceptance();
    }

    Inspection saved = inspections.saveAndFlush(reinspection);
    if (reinspectionVerificationsProvider != null) {
      reinspectionVerificationsProvider.ifAvailable(
          svc -> svc.initializeVerificationsForReinspection(saved.getId(), source.getId()));
    }
    if (saved.getInspectorId() != null) {
      eventPublisher.publishEvent(
          new InspectionAssignedEvent(
              saved.getId(),
              saved.getOwnerCustomerId(),
              saved.getInspectorId(),
              saved.getPlannedStartAt()));
    }
    return toResponse(saved, asset);
  }

  @Transactional(readOnly = true)
  public InspectionResponse get(UUID actorId, UUID inspectionId) {
    Inspection inspection = findAuthorizedInspection(actorId, inspectionId);
    Asset asset = findAssetForResponse(inspection.getAssetId());
    return toResponse(inspection, asset);
  }

  private void applyCatalogItemRequirements(Inspection inspection, Asset asset) {
    List<String> assetItems = asset.getInspectionItems();
    if (assetItems.isEmpty() || catalogItems == null) {
      return;
    }
    List<InspectionItem> templates =
        catalogItems.findAllByOrderByCategoryIdAscSortOrderAscCreatedAtAsc();
    if (templates.isEmpty()) {
      return;
    }
    List<InspectionItemRequirement> requirements = new ArrayList<>();
    boolean hasNonZeroQuota = false;
    for (String itemLabel : assetItems) {
      String normalized = itemLabel == null ? "" : itemLabel.trim();
      if (normalized.isEmpty()) {
        continue;
      }
      InspectionItem matched =
          templates.stream()
              .filter(InspectionItem::isActive)
              .filter(
                  t ->
                      normalized.equalsIgnoreCase(t.getLabel() == null ? "" : t.getLabel().trim())
                          || normalized.equalsIgnoreCase(
                              t.getLabelVi() == null ? "" : t.getLabelVi().trim()))
              .findFirst()
              .orElse(null);
      int minPhotos = matched != null ? matched.getDefaultMinPhotos() : 0;
      int minVideos = matched != null ? matched.getDefaultMinVideos() : 0;
      if (minPhotos > 0 || minVideos > 0) {
        hasNonZeroQuota = true;
      }
      requirements.add(new InspectionItemRequirement(normalized, minPhotos, minVideos));
    }
    if (hasNonZeroQuota) {
      inspection.setInspectionItems(assetItems);
      inspection.setInspectionItemRequirements(requirements);
    }
  }

  private Asset findAssetForResponse(UUID assetId) {
    if (assetId == null) {
      return null;
    }
    return assets.findDetailedById(assetId).or(() -> assets.findById(assetId)).orElse(null);
  }

  private static final int ASSET_PHOTO_THUMB_LONG_EDGE = 240;
  private static final int ASSET_PHOTO_THUMB_JPEG_QUALITY = 75;

  @Transactional(readOnly = true)
  public FlightPermitContent openAssetPhoto(UUID actorId, UUID inspectionId, UUID documentId) {
    return openAssetPhoto(actorId, inspectionId, documentId, "primary");
  }

  @Transactional(readOnly = true)
  public FlightPermitContent openAssetPhoto(
      UUID actorId, UUID inspectionId, UUID documentId, String rawVariant) {
    String variant = MediaTicketService.normalizeVariant(rawVariant);
    Inspection inspection = findAuthorizedInspection(actorId, inspectionId);
    Asset asset =
        assets
            .findDetailedById(inspection.getAssetId())
            .or(() -> assets.findById(inspection.getAssetId()))
            .orElseThrow(
                () -> new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Asset not found"));
    AssetDocument photo =
        asset.getDocuments().stream()
            .filter(
                d ->
                    d.getId().equals(documentId)
                        && d.getContentType() != null
                        && d.getContentType().startsWith("image/"))
            .findFirst()
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Asset photo not found"));
    if (objectStore.isEmpty()) {
      throw new BusinessException(
          HttpStatus.BAD_GATEWAY, "STORAGE_UNAVAILABLE", "Object storage is not configured");
    }
    try (java.io.InputStream input = objectStore.get().open(photo.getObjectKey())) {
      byte[] bytes = input.readAllBytes();
      if ("thumb".equals(variant)) {
        ImageCompressionSupport.PdfImageResult thumb =
            ImageCompressionSupport.normalizeForPdf(
                bytes,
                photo.getContentType(),
                ASSET_PHOTO_THUMB_LONG_EDGE,
                ASSET_PHOTO_THUMB_JPEG_QUALITY);
        String thumbFileName =
            ImageCompressionSupport.normalizeFileNameExtension(
                photo.getFileName(), thumb.contentType());
        return new FlightPermitContent(thumbFileName, thumb.contentType(), thumb.bytes());
      }
      return new FlightPermitContent(photo.getFileName(), photo.getContentType(), bytes);
    } catch (IOException ex) {
      throw new BusinessException(
          HttpStatus.NOT_FOUND, "ASSET_PHOTO_NOT_FOUND", "Asset photo file could not be loaded.");
    }
  }

  private Inspection findAuthorizedInspection(UUID actorId, UUID inspectionId) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (actor.hasRole(Roles.ADMIN) || actor.hasRole(Roles.MANAGER)) {
      return inspections
          .findById(inspectionId)
          .orElseThrow(
              () ->
                  new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
    }
    if (actor.isInspectorPartner() || actor.hasRole(Roles.INSPECTOR)) {
      return inspections
          .findAssignedByInspector(inspectionId, actor.id())
          .orElseThrow(
              () ->
                  new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
    }
    UUID ownerCustomerId = actor.ownerCustomerId();
    return inspections
        .findByIdAndOwnerCustomerId(inspectionId, ownerCustomerId)
        .orElseThrow(
            () -> new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
  }

  @Transactional
  public InspectionResponse uploadFlightPermit(
      UUID actorId,
      UUID inspectionId,
      String fileKey,
      String fileName,
      byte[] content,
      String contentType,
      String permitNumber,
      String issuingAuthority,
      Instant validFrom,
      Instant validTo,
      String droneSerial,
      Integer maxAltitudeM) {
    requireActive(actorId);
    Inspection inspection =
        inspections
            .findAssignedByInspector(inspectionId, actorId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.FORBIDDEN,
                        "FORBIDDEN",
                        "Only the assigned inspector can upload the flight permit."));

    if (inspection.getStatus() != InspectionStatus.SCHEDULED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "INVALID_STATE",
          "Flight permit can only be uploaded or replaced while the inspection is SCHEDULED.");
    }

    if (inspection.isReassignmentRequired()
        || inspection.getAssignmentStatus() == AssignmentStatus.DECLINED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "REASSIGNMENT_REQUIRED",
          "This inspection was declined and is awaiting manager reassignment or rescheduling.");
    }
    if (inspection.getAssignmentStatus() == AssignmentStatus.PENDING_ACCEPTANCE) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "ASSIGNMENT_NOT_ACCEPTED",
          "The assigned inspector must accept this mission before uploading a flight permit.");
    }

    Instant now = DemoClock.now();
    Drone assignedDrone = requireValidPilotAndDroneForPermit(inspection, now);
    Asset asset =
        assets
            .findByIdAndOwnerCustomerId(inspection.getAssetId(), inspection.getOwnerCustomerId())
            .orElse(null);
    FlightPermitPolicy.validateMetadataAndCrossChecks(
        inspection,
        assignedDrone,
        permitNumber,
        issuingAuthority,
        validFrom,
        validTo,
        droneSerial,
        maxAltitudeM,
        now);

    String effectiveName =
        fileName != null && !fileName.isBlank() ? fileName.trim() : "flight-permit.pdf";
    String effectiveContentType = FlightPermitPolicy.resolveContentType(contentType, effectiveName);
    String fileSha256 = null;
    Long fileSizeBytes = null;
    String effectiveKey = fileKey;

    if (content != null) {
      FlightPermitPolicy.ValidatedPermitFile validated =
          FlightPermitPolicy.validateFile(content, contentType, effectiveName);
      effectiveContentType = validated.contentType();
      fileSha256 = validated.sha256();
      fileSizeBytes = validated.sizeBytes();
      if (objectStore.isPresent()) {
        effectiveKey =
            "inspections/"
                + inspectionId
                + "/flight-permit/"
                + UUID.randomUUID()
                + "-"
                + effectiveName;
        try {
          objectStore
              .get()
              .put(
                  effectiveKey,
                  effectiveContentType,
                  content.length,
                  new ByteArrayInputStream(content));
        } catch (IOException e) {
          throw new BusinessException(
              HttpStatus.BAD_GATEWAY, "STORAGE_FAILED", "Failed to store flight permit file.");
        }
      }
    }

    if (effectiveKey == null || effectiveKey.isBlank()) {
      effectiveKey = "permits/" + UUID.randomUUID() + "-" + effectiveName;
    }

    inspection.recordFlightPermit(
        effectiveKey,
        effectiveName,
        permitNumber,
        issuingAuthority,
        validFrom,
        validTo,
        droneSerial,
        maxAltitudeM,
        fileSha256,
        fileSizeBytes,
        effectiveContentType,
        now,
        actorId);
    Inspection saved = inspections.saveAndFlush(inspection);
    eventPublisher.publishEvent(
        new FlightPermitSubmittedEvent(
            saved.getId(),
            saved.getOwnerCustomerId(),
            saved.getInspectorId(),
            actorId,
            saved.getFlightPermitNumber(),
            saved.getFlightPermitAuthority(),
            now));
    return toResponse(saved, asset);
  }

  private Drone requireValidPilotAndDroneForPermit(Inspection inspection, Instant permitCheckAt) {
    UserAccess.ActiveUser assignedInspector =
        userAccess
            .findActiveUser(inspection.getInspectorId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_INSPECTOR",
                        "Assigned inspector is no longer active."));

    Instant plannedFlightAt =
        inspection.getPlannedStartAt() != null ? inspection.getPlannedStartAt() : permitCheckAt;
    if (!assignedInspector.hasValidPilotLicense(permitCheckAt)
        || !assignedInspector.hasValidPilotLicense(plannedFlightAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_REQUIRED",
          "The assigned inspector must hold a current license with an uploaded license scan through the planned flight.");
    }

    if (inspection.getDroneId() == null) {
      return null;
    }
    Drone assignedDrone = drones.findById(inspection.getDroneId()).orElse(null);
    if (assignedDrone == null || assignedDrone.getServiceability() != DroneServiceability.ACTIVE) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DRONE", "Assigned drone is no longer active.");
    }
    if (assignedDrone.getRegistrationExpiresAt() != null
        && (!assignedDrone.getRegistrationExpiresAt().isAfter(permitCheckAt)
            || !assignedDrone.getRegistrationExpiresAt().isAfter(plannedFlightAt))) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_EXPIRED",
          "Assigned drone registration has expired or expires before the planned flight.");
    }
    if (!assignedDrone.hasCurrentRegistration(permitCheckAt)
        || !assignedDrone.hasCurrentRegistration(plannedFlightAt)
        || !assignedDrone.hasKnownMtow()) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_INVALID",
          "Assigned drone must have current registration evidence and known MTOW before a flight permit is uploaded.");
    }
    if (!assignedInspector.isLicenseClassQualifiedForDrone(
        assignedDrone.hasKnownMtow(), assignedDrone.requiresClassBForSafety())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_CLASS_INSUFFICIENT",
          "Assigned inspector must have a recognized license class matching a known drone MTOW.");
    }
    return assignedDrone;
  }

  public record FlightPermitContent(String fileName, String contentType, byte[] bytes) {}

  @Transactional(readOnly = true)
  public FlightPermitContent openFlightPermit(UUID actorId, UUID inspectionId) {
    InspectionResponse detail = get(actorId, inspectionId);
    if (detail.flightPermitFileKey() == null || detail.flightPermitFileKey().isBlank()) {
      throw new BusinessException(
          HttpStatus.NOT_FOUND,
          "FLIGHT_PERMIT_NOT_FOUND",
          "No flight permit has been recorded for this inspection.");
    }
    String fileName =
        detail.flightPermitFileName() != null && !detail.flightPermitFileName().isBlank()
            ? detail.flightPermitFileName()
            : "flight-permit.pdf";
    String contentType =
        detail.flightPermitContentType() != null && !detail.flightPermitContentType().isBlank()
            ? detail.flightPermitContentType()
            : FlightPermitPolicy.resolveContentType(null, fileName);

    if (objectStore.isPresent()) {
      try (java.io.InputStream input = objectStore.get().open(detail.flightPermitFileKey())) {
        byte[] bytes = input.readAllBytes();
        if (bytes.length > 0) {
          return new FlightPermitContent(fileName, contentType, bytes);
        }
      } catch (Exception ignored) {
        // Fall through to generated permit summary PDF when seeded key has no stored object
      }
    }

    byte[] fallbackPdf = renderFallbackPermitPdf(detail, fileName);
    return new FlightPermitContent(
        fileName.endsWith(".pdf") ? fileName : fileName + ".pdf", "application/pdf", fallbackPdf);
  }

  private byte[] renderFallbackPermitPdf(InspectionResponse detail, String fileName) {
    String html =
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="UTF-8" />
          <style>
            body { font-family: sans-serif; padding: 32px; color: #111827; }
            .box { border: 1px solid #d1d5db; border-radius: 8px; padding: 24px; }
            h1 { font-size: 18px; margin: 0 0 8px 0; color: #0f172a; }
            p { font-size: 12px; color: #4b5563; margin: 4px 0; }
            .row { margin-top: 12px; font-size: 13px; }
            .label { font-weight: bold; color: #374151; }
          </style>
        </head>
        <body>
          <div class="box">
            <h1>Flight Permit Record</h1>
            <p>Recorded mission flight permit document in SmartDroneInspection.</p>
            <div class="row"><span class="label">Permit File:</span> %s</div>
            <div class="row"><span class="label">Inspection ID:</span> %s</div>
            <div class="row"><span class="label">Target Asset:</span> %s</div>
            <div class="row"><span class="label">Assigned Drone:</span> %s</div>
          </div>
        </body>
        </html>
        """
            .formatted(
                escapeXml(fileName),
                escapeXml(String.valueOf(detail.id())),
                escapeXml(detail.assetName() != null ? detail.assetName() : "—"),
                escapeXml(
                    detail.droneSerialNumber() != null
                        ? (detail.droneModel() != null
                            ? detail.droneModel() + " (" + detail.droneSerialNumber() + ")"
                            : detail.droneSerialNumber())
                        : "—"));
    try (java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
      com.openhtmltopdf.pdfboxout.PdfRendererBuilder builder =
          new com.openhtmltopdf.pdfboxout.PdfRendererBuilder();
      builder.useFastMode();
      builder.withHtmlContent(html, null);
      builder.toStream(out);
      builder.run();
      return out.toByteArray();
    } catch (Exception e) {
      throw new BusinessException(
          HttpStatus.NOT_FOUND,
          "FLIGHT_PERMIT_NOT_FOUND",
          "Flight permit file could not be loaded.");
    }
  }

  private static String escapeXml(String input) {
    if (input == null) return "";
    return input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }

  @Transactional(readOnly = true)
  public InspectionScheduleAvailabilityResponse getScheduleAvailability(
      UUID actorId, UUID inspectionId, Instant from, Instant to) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.MANAGER)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Managers can inspect schedule availability.");
    }
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied.");
    }

    Instant effectiveFrom = from != null ? from : DemoClock.now().minus(1, ChronoUnit.DAYS);
    Instant effectiveTo = to != null ? to : effectiveFrom.plus(45, ChronoUnit.DAYS);
    if (!effectiveTo.isAfter(effectiveFrom)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DATES", "Availability end must be after start.");
    }
    if (Duration.between(effectiveFrom, effectiveTo).toDays() > 120) {
      effectiveTo = effectiveFrom.plus(120, ChronoUnit.DAYS);
    }

    Map<UUID, UserAccess.ActiveUser> inspectorUsers = new LinkedHashMap<>();
    for (UserAccess.ActiveUser partner : userAccess.listActiveInspectorPartners()) {
      if (partner.id() != null) {
        inspectorUsers.put(partner.id(), partner);
      }
    }
    if (inspection.getInspectorId() != null
        && !inspectorUsers.containsKey(inspection.getInspectorId())) {
      userAccess
          .findActiveUser(inspection.getInspectorId())
          .or(() -> userAccess.findUser(inspection.getInspectorId()))
          .ifPresent(user -> inspectorUsers.put(user.id(), user));
    }

    List<Inspection> activeInspections =
        inspections.findActiveScheduledWindowsInRangeExcluding(
            effectiveFrom, effectiveTo, inspectionId);
    List<UUID> assetIds =
        activeInspections.stream()
            .map(Inspection::getAssetId)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    Map<UUID, String> assetNames = new HashMap<>();
    if (!assetIds.isEmpty()) {
      for (Asset asset : assets.findAllById(assetIds)) {
        assetNames.put(asset.getId(), asset.getName());
      }
    }

    Map<UUID, List<InspectionScheduleAvailabilityResponse.BusySlot>> slotsByInspector =
        new HashMap<>();
    List<InspectionScheduleAvailabilityResponse.BusySlot> droneSlots = new ArrayList<>();
    Set<UUID> seenInspectionIds = new HashSet<>();
    UUID currentDroneId = inspection.getDroneId();

    for (Inspection other : activeInspections) {
      if (!inspection.isPartnerAssignment()
          && !Objects.equals(other.getOwnerCustomerId(), inspection.getOwnerCustomerId())) {
        continue;
      }
      seenInspectionIds.add(other.getId());
      InspectionScheduleAvailabilityResponse.BusySlot slot =
          new InspectionScheduleAvailabilityResponse.BusySlot(
              other.getId(),
              other.getInspectorId(),
              other.getDroneId(),
              other.getPlannedStartAt(),
              other.getPlannedEndAt(),
              assetNames.get(other.getAssetId()),
              other.getStatus().name(),
              "INSPECTION");
      if (other.getInspectorId() != null) {
        slotsByInspector
            .computeIfAbsent(other.getInspectorId(), ignored -> new ArrayList<>())
            .add(slot);
      }
      if (currentDroneId != null && currentDroneId.equals(other.getDroneId())) {
        droneSlots.add(slot);
      }
    }

    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    if (syncPort != null) {
      for (InspectionContractSyncPort.BusyOccurrenceSlot occ :
          syncPort.findBusySlotsInRange(effectiveFrom, effectiveTo, inspectionId)) {
        if (occ.inspectionId() != null && seenInspectionIds.contains(occ.inspectionId())) {
          continue;
        }
        InspectionScheduleAvailabilityResponse.BusySlot slot =
            new InspectionScheduleAvailabilityResponse.BusySlot(
                occ.inspectionId(),
                occ.inspectorId(),
                occ.droneId(),
                occ.startAt(),
                occ.endAt(),
                occ.assetName(),
                "ASSIGNED",
                "OCCURRENCE");
        if (occ.inspectorId() != null) {
          slotsByInspector
              .computeIfAbsent(occ.inspectorId(), ignored -> new ArrayList<>())
              .add(slot);
        }
        if (currentDroneId != null && currentDroneId.equals(occ.droneId())) {
          droneSlots.add(slot);
        }
      }
    }

    Comparator<InspectionScheduleAvailabilityResponse.BusySlot> byStart =
        Comparator.comparing(
            InspectionScheduleAvailabilityResponse.BusySlot::startAt,
            Comparator.nullsLast(Comparator.naturalOrder()));
    droneSlots.sort(byStart);

    List<InspectionScheduleAvailabilityResponse.InspectorAvailability> inspectorAvailabilities =
        inspectorUsers.values().stream()
            .map(
                user -> {
                  List<InspectionScheduleAvailabilityResponse.BusySlot> slots =
                      new ArrayList<>(slotsByInspector.getOrDefault(user.id(), List.of()));
                  slots.sort(byStart);
                  boolean isCurrent = Objects.equals(user.id(), inspection.getInspectorId());
                  return new InspectionScheduleAvailabilityResponse.InspectorAvailability(
                      user.id(),
                      user.fullName(),
                      user.avatarUrl(),
                      isCurrent,
                      user.pilotLicenseExpiresAt(),
                      slots);
                })
            .sorted(
                Comparator.comparing(
                        InspectionScheduleAvailabilityResponse.InspectorAvailability::current)
                    .reversed()
                    .thenComparing(
                        item -> item.fullName() != null ? item.fullName() : "",
                        String.CASE_INSENSITIVE_ORDER))
            .toList();

    UserAccess.ActiveUser currentInspector =
        inspection.getInspectorId() != null
            ? inspectorUsers.get(inspection.getInspectorId())
            : null;
    String currentDroneLabel = null;
    if (currentDroneId != null) {
      Drone currentDrone = drones.findById(currentDroneId).orElse(null);
      if (currentDrone != null) {
        String model = currentDrone.getModel();
        String serial = currentDrone.getSerialNumber();
        if (model != null && !model.isBlank() && serial != null && !serial.isBlank()) {
          currentDroneLabel = model + " · " + serial;
        } else if (model != null && !model.isBlank()) {
          currentDroneLabel = model;
        } else {
          currentDroneLabel = serial;
        }
      }
    }

    return new InspectionScheduleAvailabilityResponse(
        inspection.getId(),
        inspection.getInspectorId(),
        currentInspector != null ? currentInspector.fullName() : null,
        currentDroneId,
        currentDroneLabel,
        effectiveFrom,
        effectiveTo,
        inspectorAvailabilities,
        droneSlots);
  }

  @Transactional
  public InspectionResponse reschedule(
      UUID actorId, UUID inspectionId, Instant plannedStartAt, Instant plannedEndAt) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.MANAGER)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Managers can reschedule an inspection.");
    }
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));

    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied.");
    }

    requireRecoverableForDispatch(
        inspection,
        "Only a scheduled or field-completed inspection can be rescheduled.",
        "Cannot reschedule an inspection after a report has been submitted, approved, or published.");

    if (plannedStartAt == null || plannedEndAt == null || !plannedEndAt.isAfter(plannedStartAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DATES", "Planned end must be after planned start.");
    }
    if (!plannedEndAt.isAfter(DemoClock.now())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "SCHEDULE_WINDOW_EXPIRED",
          "Rescheduled end time must be in the future.");
    }

    UserAccess.ActiveUser assignedInspector =
        validateInspectorForDispatch(
            inspection.getInspectorId(),
            plannedStartAt,
            "Assigned inspector must be active.",
            "Assigned inspector's pilot license expires before the rescheduled inspection start time.",
            "PILOT_LICENSE_INVALID",
            "Assigned inspector must have a current license and uploaded scan at the planned start time.");
    validateDroneForDispatch(
        inspection,
        assignedInspector,
        inspection.getDroneId(),
        plannedStartAt,
        false,
        "before the rescheduled inspection start time.");

    if (!inspection.isReassignmentRequired()
        && hasScheduleConflictExcluding(
            inspection,
            inspection.getInspectorId(),
            inspection.getDroneId(),
            plannedStartAt,
            plannedEndAt)) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SCHEDULE_CONFLICT",
          "The assigned inspector or drone has a schedule conflict in the rescheduled window.");
    }
    inspection.updatePlannedWindow(plannedStartAt, plannedEndAt);
    Inspection saved = inspections.saveAndFlush(inspection);
    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    if (syncPort != null) {
      syncPort.syncRescheduleFromInspection(saved.getId(), plannedStartAt, plannedEndAt);
    }
    eventPublisher.publishEvent(
        new InspectionRescheduledEvent(
            saved.getId(),
            saved.getOwnerCustomerId(),
            saved.getInspectorId(),
            saved.getPlannedStartAt(),
            saved.getPlannedEndAt()));
    Asset asset = assets.findById(saved.getAssetId()).orElse(null);
    return toResponse(saved, asset);
  }

  @Transactional
  public InspectionResponse updateDispatch(
      UUID actorId,
      UUID inspectionId,
      Instant plannedStartAt,
      Instant plannedEndAt,
      UUID newInspectorId,
      UUID newDroneId) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.MANAGER)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Managers can update inspection dispatch.");
    }
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));

    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied.");
    }

    requireRecoverableForDispatch(
        inspection,
        "Only a scheduled or field-completed inspection can be updated.",
        "Cannot update dispatch after a report has been submitted, approved, or published.");

    if (plannedStartAt == null || plannedEndAt == null || !plannedEndAt.isAfter(plannedStartAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DATES", "Planned end must be after planned start.");
    }
    if (!plannedEndAt.isAfter(DemoClock.now())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "SCHEDULE_WINDOW_EXPIRED",
          "Rescheduled end time must be in the future.");
    }

    UUID previousInspectorId = inspection.getInspectorId();
    UUID previousDroneId = inspection.getDroneId();
    UUID targetInspectorId = newInspectorId != null ? newInspectorId : previousInspectorId;
    boolean inspectorChanged = !Objects.equals(previousInspectorId, targetInspectorId);

    UUID effectiveDroneId = newDroneId;
    if (effectiveDroneId == null && inspection.isPartnerAssignment() && inspectorChanged) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "INVALID_DRONE",
          "Partner inspection reassignment requires selecting a drone owned by the new Inspector.");
    }
    if (effectiveDroneId == null) {
      effectiveDroneId = previousDroneId;
    }

    boolean droneChanged = !Objects.equals(previousDroneId, effectiveDroneId);
    boolean crewChanged = inspectorChanged || droneChanged;
    boolean windowChanged =
        !Objects.equals(inspection.getPlannedStartAt(), plannedStartAt)
            || !Objects.equals(inspection.getPlannedEndAt(), plannedEndAt);
    boolean wasReassignmentRequired = inspection.isReassignmentRequired();

    if (wasReassignmentRequired && !windowChanged && !crewChanged && newInspectorId == null) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "REASSIGNMENT_REQUIRED",
          "Select an inspector or choose a different schedule window before saving.");
    }

    UserAccess.ActiveUser targetInspector =
        validateInspectorForDispatch(
            targetInspectorId,
            plannedStartAt,
            inspectorChanged
                ? "Assigned inspector must be active and eligible for this inspection."
                : "Assigned inspector must be active.",
            "Assigned inspector's pilot license expires before the planned inspection start time.",
            inspectorChanged ? "PILOT_LICENSE_REQUIRED" : "PILOT_LICENSE_INVALID",
            "Assigned inspector must hold a current pilot license with uploaded evidence.");

    validateDroneForDispatch(
        inspection,
        targetInspector,
        effectiveDroneId,
        plannedStartAt,
        newDroneId != null || (inspection.isPartnerAssignment() && inspectorChanged),
        "before the planned inspection start time.");

    boolean assignmentUpdated = crewChanged || wasReassignmentRequired;

    if (hasScheduleConflictExcluding(
        inspection, targetInspector.id(), effectiveDroneId, plannedStartAt, plannedEndAt)) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SCHEDULE_CONFLICT",
          "The selected inspector or drone has a schedule conflict during this planned window.");
    }

    if (windowChanged) {
      inspection.updatePlannedWindow(plannedStartAt, plannedEndAt);
    }
    if (assignmentUpdated) {
      inspection.reassign(targetInspector.id(), effectiveDroneId);
    }
    Inspection saved = inspections.saveAndFlush(inspection);

    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    if (syncPort != null) {
      if (windowChanged) {
        syncPort.syncRescheduleFromInspection(saved.getId(), plannedStartAt, plannedEndAt);
      }
      if (assignmentUpdated) {
        syncPort.syncReassignFromInspection(saved.getId(), targetInspector.id(), effectiveDroneId);
      }
    }

    if (assignmentUpdated) {
      eventPublisher.publishEvent(
          new InspectionAssignedEvent(
              saved.getId(),
              saved.getOwnerCustomerId(),
              saved.getInspectorId(),
              saved.getPlannedStartAt(),
              true,
              !inspectorChanged && droneChanged));
      if (inspectorChanged && previousInspectorId != null) {
        eventPublisher.publishEvent(
            new InspectionAssignmentRevokedEvent(
                saved.getId(),
                saved.getOwnerCustomerId(),
                previousInspectorId,
                saved.getInspectorId(),
                Instant.now()));
      }
    }
    if (windowChanged && !assignmentUpdated) {
      eventPublisher.publishEvent(
          new InspectionRescheduledEvent(
              saved.getId(),
              saved.getOwnerCustomerId(),
              saved.getInspectorId(),
              saved.getPlannedStartAt(),
              saved.getPlannedEndAt()));
    }

    Asset asset = assets.findById(saved.getAssetId()).orElse(null);
    return toResponse(saved, asset);
  }

  private UserAccess.ActiveUser validateInspectorForDispatch(
      UUID inspectorId,
      Instant checkAt,
      String inactiveMessage,
      String expiredMessage,
      String invalidLicenseCode,
      String invalidLicenseMessage) {
    UserAccess.ActiveUser inspector =
        userAccess
            .findActiveUser(inspectorId)
            .filter(u -> u.hasRole(Roles.INSPECTOR))
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.BAD_REQUEST, "INVALID_INSPECTOR", inactiveMessage));
    if (inspector.pilotLicenseExpiresAt() != null
        && !inspector.pilotLicenseExpiresAt().isAfter(checkAt)) {
      throw new BusinessException(HttpStatus.BAD_REQUEST, "PILOT_LICENSE_EXPIRED", expiredMessage);
    }
    if (!inspector.hasValidPilotLicense(checkAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, invalidLicenseCode, invalidLicenseMessage);
    }
    return inspector;
  }

  private void validateDroneForDispatch(
      Inspection inspection,
      UserAccess.ActiveUser targetInspector,
      UUID droneId,
      Instant checkAt,
      boolean verifyPartnerOrCustomerScope,
      String expirySuffix) {
    if (droneId == null) {
      return;
    }
    Drone drone = drones.findById(droneId).orElse(null);
    if (drone == null || drone.getServiceability() != DroneServiceability.ACTIVE) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "INVALID_DRONE",
          verifyPartnerOrCustomerScope
              ? "Assigned drone must be active and owned by the eligible scope."
              : "Assigned drone must be active.");
    }
    if (verifyPartnerOrCustomerScope) {
      boolean scopeOk =
          inspection.isPartnerAssignment()
              ? targetInspector.id().equals(drone.getInspectorOwnerId())
              : inspection.getOwnerCustomerId().equals(drone.getOwnerCustomerId());
      if (!scopeOk) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "INVALID_DRONE",
            "Assigned drone must be active and owned by the eligible scope.");
      }
    } else if (inspection.isPartnerAssignment()
        && !targetInspector.id().equals(drone.getInspectorOwnerId())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "INVALID_DRONE",
          "Partner inspection reassignment requires a drone owned by the new Inspector.");
    }
    if (drone.getRegistrationExpiresAt() != null
        && !drone.getRegistrationExpiresAt().isAfter(checkAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_EXPIRED",
          "Assigned drone registration expires " + expirySuffix);
    }
    if (!drone.hasCurrentRegistration(checkAt) || !drone.hasKnownMtow()) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "DRONE_REGISTRATION_INVALID",
          "Assigned drone must have current registration evidence and known MTOW.");
    }
    if (!targetInspector.isLicenseClassQualifiedForDrone(
        drone.hasKnownMtow(), drone.requiresClassBForSafety())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_CLASS_INSUFFICIENT",
          "Assigned drone has MTOW >= 2 kg (Category 3+ under Decree 288/2025/ND-CP) and requires a Class B pilot license.");
    }
  }

  @Transactional
  public InspectionResponse reassign(
      UUID actorId, UUID inspectionId, UUID newInspectorId, UUID newDroneId) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.MANAGER)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Managers can reassign an inspection.");
    }
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));

    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied.");
    }

    requireRecoverableForDispatch(
        inspection,
        "Only a scheduled or field-completed inspection can be reassigned.",
        "Cannot reassign an inspection after a report has been submitted, approved, or published.");
    if (inspection.getPlannedEndAt() != null
        && DemoClock.now().isAfter(inspection.getPlannedEndAt())) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SCHEDULE_WINDOW_EXPIRED",
          "The scheduled flight window has elapsed. Reschedule the inspection to a future window before reassigning an inspector.");
    }

    UserAccess.ActiveUser newInspector =
        userAccess
            .findActiveUser(newInspectorId)
            .filter(u -> u.hasRole(Roles.INSPECTOR))
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_INSPECTOR",
                        "Assigned inspector must be active and eligible for this inspection."));

    Instant checkAt =
        inspection.getPlannedStartAt() != null ? inspection.getPlannedStartAt() : DemoClock.now();
    if (!newInspector.hasValidPilotLicense(checkAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "PILOT_LICENSE_REQUIRED",
          "The assigned inspector must hold a current pilot license with uploaded evidence.");
    }

    UUID effectiveDroneId = newDroneId;
    if (effectiveDroneId == null
        && inspection.isPartnerAssignment()
        && !newInspector.id().equals(inspection.getInspectorId())) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "INVALID_DRONE",
          "Partner inspection reassignment requires selecting a drone owned by the new Inspector.");
    }
    if (effectiveDroneId == null) {
      effectiveDroneId = inspection.getDroneId();
    }

    if (newDroneId != null) {
      Drone newDrone =
          drones
              .findById(newDroneId)
              .filter(d -> d.getServiceability() == DroneServiceability.ACTIVE)
              .filter(
                  d ->
                      inspection.isPartnerAssignment()
                          ? newInspector.id().equals(d.getInspectorOwnerId())
                          : inspection.getOwnerCustomerId().equals(d.getOwnerCustomerId()))
              .orElseThrow(
                  () ->
                      new BusinessException(
                          HttpStatus.BAD_REQUEST,
                          "INVALID_DRONE",
                          "Assigned drone must be active and owned by the eligible scope."));
      if (newDrone.getRegistrationExpiresAt() != null
          && !newDrone.getRegistrationExpiresAt().isAfter(checkAt)) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "DRONE_REGISTRATION_EXPIRED",
            "Assigned drone registration expires before the planned inspection start time.");
      }
      if (!newDrone.hasCurrentRegistration(checkAt) || !newDrone.hasKnownMtow()) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "DRONE_REGISTRATION_INVALID",
            "Assigned drone must have current registration evidence and known MTOW.");
      }
      if (!newInspector.isLicenseClassQualifiedForDrone(
          newDrone.hasKnownMtow(), newDrone.requiresClassBForSafety())) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "PILOT_LICENSE_CLASS_INSUFFICIENT",
            "Assigned drone has MTOW >= 2 kg (Category 3+ under Decree 288/2025/ND-CP) and requires a Class B pilot license.");
      }
    } else if (effectiveDroneId != null) {
      Drone currentDrone = drones.findById(effectiveDroneId).orElse(null);
      if (currentDrone == null || currentDrone.getServiceability() != DroneServiceability.ACTIVE) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST, "INVALID_DRONE", "Assigned drone must be active.");
      }
      if (inspection.isPartnerAssignment()
          && !newInspector.id().equals(currentDrone.getInspectorOwnerId())) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "INVALID_DRONE",
            "Partner inspection reassignment requires a drone owned by the new Inspector.");
      }
      if (currentDrone.getRegistrationExpiresAt() != null
          && !currentDrone.getRegistrationExpiresAt().isAfter(checkAt)) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "DRONE_REGISTRATION_EXPIRED",
            "Assigned drone registration expires before the planned inspection start time.");
      }
      if (!currentDrone.hasCurrentRegistration(checkAt) || !currentDrone.hasKnownMtow()) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "DRONE_REGISTRATION_INVALID",
            "The assigned drone must have a current registration and known MTOW.");
      }
      if (!newInspector.isLicenseClassQualifiedForDrone(
          currentDrone.hasKnownMtow(), currentDrone.requiresClassBForSafety())) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "PILOT_LICENSE_CLASS_INSUFFICIENT",
            "Assigned drone has MTOW >= 2 kg (Category 3+ under Decree 288/2025/ND-CP) and requires a Class B pilot license.");
      }
    }

    if (inspection.getPlannedStartAt() != null
        && inspection.getPlannedEndAt() != null
        && hasScheduleConflictExcluding(
            inspection,
            newInspector.id(),
            effectiveDroneId,
            inspection.getPlannedStartAt(),
            inspection.getPlannedEndAt())) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SCHEDULE_CONFLICT",
          "The selected inspector or drone has a schedule conflict during this planned window.");
    }

    UUID previousInspectorId = inspection.getInspectorId();
    UUID previousDroneId = inspection.getDroneId();
    boolean sameInspector = java.util.Objects.equals(previousInspectorId, newInspector.id());
    boolean droneChanged = !java.util.Objects.equals(previousDroneId, effectiveDroneId);
    inspection.reassign(newInspector.id(), effectiveDroneId);
    Inspection saved = inspections.saveAndFlush(inspection);

    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    if (syncPort != null) {
      syncPort.syncReassignFromInspection(saved.getId(), newInspector.id(), effectiveDroneId);
    }

    eventPublisher.publishEvent(
        new InspectionAssignedEvent(
            saved.getId(),
            saved.getOwnerCustomerId(),
            saved.getInspectorId(),
            saved.getPlannedStartAt(),
            true,
            sameInspector && droneChanged));
    if (previousInspectorId != null && !previousInspectorId.equals(newInspector.id())) {
      eventPublisher.publishEvent(
          new InspectionAssignmentRevokedEvent(
              saved.getId(),
              saved.getOwnerCustomerId(),
              previousInspectorId,
              newInspector.id(),
              Instant.now()));
    }

    Asset asset = assets.findById(saved.getAssetId()).orElse(null);
    return toResponse(saved, asset);
  }

  @Transactional
  public InspectionResponse acceptAssignment(UUID actorId, UUID inspectionId) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.INSPECTOR)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Only the assigned inspector may accept a scheduled inspection.");
    }
    Inspection inspection =
        inspections
            .findAssignedByInspectorWithLock(inspectionId, actorId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
    if (inspection.getStatus() != InspectionStatus.SCHEDULED
        && inspection.getStatus() != InspectionStatus.FIELD_COMPLETED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "INVALID_STATE",
          "Only a scheduled or field-completed inspection can be accepted before resuming field work.");
    }
    if (inspection.isReassignmentRequired()
        || inspection.getAssignmentStatus() == AssignmentStatus.DECLINED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "REASSIGNMENT_REQUIRED",
          "This inspection was declined and is awaiting manager reassignment or rescheduling.");
    }
    try {
      inspection.acceptAssignment(actorId);
    } catch (IllegalStateException ex) {
      throw new BusinessException(HttpStatus.CONFLICT, "INVALID_STATE", ex.getMessage());
    }
    Inspection saved = inspections.saveAndFlush(inspection);
    eventPublisher.publishEvent(
        new InspectionAcceptedEvent(
            saved.getId(),
            saved.getOwnerCustomerId(),
            saved.getInspectorId(),
            saved.getPlannedStartAt(),
            saved.getAssignmentAcceptedAt() != null
                ? saved.getAssignmentAcceptedAt()
                : Instant.now()));
    Asset asset = assets.findById(saved.getAssetId()).orElse(null);
    return toResponse(saved, asset);
  }

  @Transactional
  public InspectionResponse decline(UUID actorId, UUID inspectionId, String reason) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.INSPECTOR)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Only the assigned inspector may decline a scheduled inspection.");
    }
    Inspection inspection =
        inspections
            .findAssignedByInspectorWithLock(inspectionId, actorId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
    if (inspection.getStatus() != InspectionStatus.SCHEDULED
        && inspection.getStatus() != InspectionStatus.FIELD_COMPLETED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "INVALID_STATE",
          "Only a scheduled or field-completed inspection can be declined before field work starts.");
    }
    FieldSessionRepository sessionRepo =
        sessionsProvider == null ? null : sessionsProvider.getIfAvailable();
    List<FieldSession> sessions =
        sessionRepo == null
            ? List.of()
            : sessionRepo.findByInspectionIdOrderByCreatedAtAsc(inspectionId);
    if (sessions.stream().anyMatch(FieldSession::isOpen)) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SESSION_ALREADY_IN_PROGRESS",
          "Cannot decline while a field session is open; abort the active session instead.");
    }
    if (inspection.getAssignmentStatus() == AssignmentStatus.ACCEPTED
        && !inspection.canWithdrawAssignment(sessions)) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "ASSIGNMENT_FIELD_WORK_STARTED",
          "Field work has already started for this assignment. Contact the Manager to change the schedule.");
    }
    try {
      inspection.decline(actorId, reason);
    } catch (IllegalArgumentException ex) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "DECLINE_REASON_REQUIRED", ex.getMessage());
    } catch (IllegalStateException ex) {
      throw new BusinessException(HttpStatus.CONFLICT, "INVALID_STATE", ex.getMessage());
    }
    Inspection saved = inspections.saveAndFlush(inspection);
    InspectorReliabilityEventRepository reliabilityRepo =
        reliabilityProvider == null ? null : reliabilityProvider.getIfAvailable();
    if (reliabilityRepo != null) {
      reliabilityRepo.save(
          new InspectorReliabilityEvent(
              actorId, saved.getId(), null, EventType.DECLINE, reason, saved.getDeclinedAt()));
    }
    eventPublisher.publishEvent(
        new InspectionDeclinedEvent(
            saved.getId(),
            saved.getOwnerCustomerId(),
            actorId,
            saved.getDeclineReason(),
            saved.getDeclinedAt()));
    Asset asset = assets.findById(saved.getAssetId()).orElse(null);
    return toResponse(saved, asset);
  }

  @Transactional(readOnly = true)
  public List<InspectionReassignCandidatePort.ReassignCandidate> evaluateReassignCandidates(
      UUID actorId, UUID inspectionId) {
    return evaluateReassignCandidates(actorId, inspectionId, null, null);
  }

  @Transactional(readOnly = true)
  public List<InspectionReassignCandidatePort.ReassignCandidate> evaluateReassignCandidates(
      UUID actorId, UUID inspectionId, Instant plannedStartAt, Instant plannedEndAt) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.MANAGER)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Managers can evaluate reassignment candidates.");
    }
    if ((plannedStartAt != null) != (plannedEndAt != null)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DATES", "Planned start and end are both required.");
    }
    if (plannedStartAt != null && !plannedEndAt.isAfter(plannedStartAt)) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "INVALID_DATES", "Planned end must be after planned start.");
    }
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));
    InspectionReassignCandidatePort port =
        reassignCandidatesProvider == null ? null : reassignCandidatesProvider.getIfAvailable();
    if (port == null) {
      return List.of();
    }
    Instant startAt =
        plannedStartAt != null
            ? plannedStartAt
            : (inspection.getPlannedStartAt() != null
                ? inspection.getPlannedStartAt()
                : DemoClock.now());
    Instant endAt =
        plannedEndAt != null
            ? plannedEndAt
            : (inspection.getPlannedEndAt() != null
                ? inspection.getPlannedEndAt()
                : startAt.plusSeconds(3600));
    return port.evaluateReassignCandidates(
        actor.id(),
        inspection.getId(),
        inspection.getAssetId(),
        inspection.getOwnerCustomerId(),
        startAt,
        endAt);
  }

  @Transactional
  public InspectionResponse cancel(UUID actorId, UUID inspectionId, String reason) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.MANAGER)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Managers can cancel an inspection.");
    }
    Inspection inspection =
        inspections
            .findWithLockById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));

    if (actor.ownerCustomerId() != null
        && !actor.ownerCustomerId().equals(inspection.getOwnerCustomerId())) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied.");
    }

    if (inspection.getStatus()
            == com.smartdroneinspection.inspections.domain.enums.InspectionStatus.COMPLETED
        || inspection.getStatus()
            == com.smartdroneinspection.inspections.domain.enums.InspectionStatus.CANCELLED) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "INVALID_STATE",
          "Inspection cannot be cancelled from status " + inspection.getStatus());
    }

    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    if (syncPort != null && syncPort.isLinkedOccurrencePaidOrAccepted(inspectionId)) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "OCCURRENCE_ALREADY_SETTLED",
          "Cannot cancel an inspection whose commercial occurrence has already been accepted or paid.");
    }

    inspection.cancel(reason);
    Inspection saved = inspections.saveAndFlush(inspection);
    if (syncPort != null) {
      syncPort.syncCancelFromInspection(saved.getId(), reason);
    }
    eventPublisher.publishEvent(
        new InspectionCancelledEvent(
            saved.getId(),
            saved.getOwnerCustomerId(),
            saved.getInspectorId(),
            reason,
            Instant.now()));
    Asset asset = assets.findById(saved.getAssetId()).orElse(null);
    return toResponse(saved, asset);
  }

  private void requireRecoverableForDispatch(
      Inspection inspection, String invalidStateMessage, String reportLockedMessage) {
    InspectionStatus status = inspection.getStatus();
    if (status != InspectionStatus.SCHEDULED && status != InspectionStatus.FIELD_COMPLETED) {
      throw new BusinessException(HttpStatus.CONFLICT, "INVALID_STATE", invalidStateMessage);
    }
    if (status != InspectionStatus.FIELD_COMPLETED) {
      return;
    }
    FieldSessionRepository sessionRepo =
        sessionsProvider == null ? null : sessionsProvider.getIfAvailable();
    if (sessionRepo != null
        && sessionRepo.findByInspectionIdOrderByCreatedAtAsc(inspection.getId()).stream()
            .anyMatch(FieldSession::isOpen)) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SESSION_ALREADY_IN_PROGRESS",
          "Cannot update dispatch while a field session is open; abort the active session first.");
    }
    InspectionReportRepository reportRepo =
        reportsProvider == null ? null : reportsProvider.getIfAvailable();
    if (reportRepo != null) {
      boolean hasSubmittedOrFinalReport =
          reportRepo.findByInspectionIdOrderByVersionNoDesc(inspection.getId()).stream()
              .map(InspectionReport::getStatus)
              .anyMatch(
                  reportStatus ->
                      reportStatus == ReportStatus.SUBMITTED
                          || reportStatus == ReportStatus.APPROVED
                          || reportStatus == ReportStatus.PUBLISHED);
      if (hasSubmittedOrFinalReport) {
        throw new BusinessException(HttpStatus.CONFLICT, "INVALID_STATE", reportLockedMessage);
      }
    }
    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    if (syncPort != null && syncPort.isLinkedOccurrencePaidOrAccepted(inspection.getId())) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "OCCURRENCE_ALREADY_SETTLED",
          "Cannot update dispatch after the commercial occurrence has been accepted or paid.");
    }
  }

  private boolean hasScheduleConflictExcluding(
      Inspection inspection, UUID inspectorId, UUID droneId, Instant start, Instant end) {
    if (start == null || end == null || inspectorId == null) {
      return false;
    }
    UUID effectiveDrone = droneId != null ? droneId : inspectorId;
    boolean inspectionConflict =
        inspection.isPartnerAssignment()
            ? inspections.hasPlatformPartnerScheduleConflictExcluding(
                inspectorId, effectiveDrone, start, end, inspection.getId())
            : inspections.hasScheduleConflictByOwnerExcluding(
                inspection.getOwnerCustomerId(),
                inspectorId,
                effectiveDrone,
                start,
                end,
                inspection.getId());
    if (inspectionConflict) {
      return true;
    }
    InspectionContractSyncPort syncPort =
        contractSyncProvider == null ? null : contractSyncProvider.getIfAvailable();
    return syncPort != null
        && syncPort.hasScheduleConflict(
            inspectorId, effectiveDrone, start, end, inspection.getId());
  }

  private InspectionResponse toResponse(Inspection inspection, Asset asset) {
    String assetName = asset == null ? null : asset.getName();
    UserAccess.ActiveUser inspectorUser =
        inspection.getInspectorId() != null
            ? userAccess
                .findActiveUser(inspection.getInspectorId())
                .or(() -> userAccess.findUser(inspection.getInspectorId()))
                .orElse(null)
            : null;
    String inspectorName = inspectorUser != null ? inspectorUser.fullName() : null;
    String inspectorAvatarUrl = inspectorUser != null ? inspectorUser.avatarUrl() : null;
    Drone drone =
        inspection.getDroneId() != null
            ? (inspection.isPartnerAssignment()
                ? drones.findById(inspection.getDroneId()).orElse(null)
                : drones
                    .findByIdAndOwnerCustomerId(
                        inspection.getDroneId(), inspection.getOwnerCustomerId())
                    .orElse(null))
            : null;

    UserAccess.ActiveUser verifiedByUser =
        inspection.getFlightPermitVerifiedBy() != null
            ? userAccess.findActiveUser(inspection.getFlightPermitVerifiedBy()).orElse(null)
            : null;
    String verifiedByName = verifiedByUser != null ? verifiedByUser.fullName() : null;
    UserAccess.ActiveUser ownerCustomerUser =
        inspection.getOwnerCustomerId() != null
            ? userAccess.findUser(inspection.getOwnerCustomerId()).orElse(null)
            : null;
    String ownerCustomerName = ownerCustomerUser != null ? ownerCustomerUser.fullName() : null;
    String ownerCustomerEmail = ownerCustomerUser != null ? ownerCustomerUser.email() : null;
    String ownerCustomerPhone = ownerCustomerUser != null ? ownerCustomerUser.phoneNumber() : null;
    String ownerCustomerAvatarUrl =
        ownerCustomerUser != null ? ownerCustomerUser.avatarUrl() : null;
    InspectionContractSyncPort syncPort =
        contractSyncProvider != null ? contractSyncProvider.getIfAvailable() : null;
    InspectionContractSyncPort.LinkedRequestInfo linkedRequest =
        syncPort != null && inspection.getId() != null
            ? syncPort.findLinkedRequestInfo(inspection.getId()).orElse(null)
            : null;
    UserAccess.ActiveUser linkedManager =
        linkedRequest != null && linkedRequest.assignedManagerId() != null
            ? userAccess.findActiveUser(linkedRequest.assignedManagerId()).orElse(null)
            : null;
    List<UserAccess.ActiveUser> activeManagers =
        linkedManager != null ? List.of() : userAccess.listActiveManagers();
    UserAccess.ActiveUser managerUser =
        linkedManager != null
            ? linkedManager
            : activeManagers.stream()
                .filter(user -> user.avatarUrl() != null && !user.avatarUrl().isBlank())
                .findFirst()
                .orElse(activeManagers.stream().findFirst().orElse(null));
    String managerName = managerUser != null ? managerUser.fullName() : null;
    String managerEmail = managerUser != null ? managerUser.email() : null;
    String managerPhone = managerUser != null ? managerUser.phoneNumber() : null;
    String managerAvatarUrl = managerUser != null ? managerUser.avatarUrl() : null;
    List<UUID> assetPhotoDocumentIds =
        asset == null
            ? List.of()
            : asset.getDocuments().stream()
                .filter(
                    doc ->
                        doc.getId() != null
                            && doc.getContentType() != null
                            && doc.getContentType().startsWith("image/"))
                .sorted(
                    java.util.Comparator.comparing(
                        doc -> !"ASSET_PHOTO".equalsIgnoreCase(doc.getDocumentType())))
                .map(AssetDocument::getId)
                .toList();

    Double inspectorAverageRating = null;
    long inspectorRatingCount = 0L;
    InspectorRatingRepository ratingRepository =
        ratingsProvider != null ? ratingsProvider.getIfAvailable() : null;
    if (ratingRepository != null && inspection.getInspectorId() != null) {
      long count = 0L;
      long sum = 0L;
      for (var row :
          ratingRepository.summarizeByInspectorIds(List.of(inspection.getInspectorId()))) {
        count += row.getRatingCount();
        sum += row.getScoreSum();
      }
      if (count > 0) {
        inspectorRatingCount = count;
        inspectorAverageRating = Math.round(((double) sum / count) * 100.0) / 100.0;
      }
    }

    return new InspectionResponse(
        inspection.getId(),
        inspection.getOwnerCustomerId(),
        inspection.getAssetId(),
        assetName,
        asset == null ? null : asset.getLocationText(),
        asset == null ? null : asset.getLatitude(),
        asset == null ? null : asset.getLongitude(),
        Inspection.resolveInspectionItems(
            inspection, asset == null ? List.of() : asset.getInspectionItems()),
        inspection.getInspectorId(),
        inspectorName,
        inspection.getDroneId(),
        drone == null ? null : drone.getSerialNumber(),
        drone == null ? null : drone.getModel(),
        drone == null ? null : drone.getServiceability().name(),
        inspection.getFlightPermitFileKey(),
        inspection.getFlightPermitFileName(),
        inspection.getPlannedStartAt(),
        inspection.getPlannedEndAt(),
        inspection.getStatus().name(),
        inspection.getCreatedAt(),
        inspection.getUpdatedAt(),
        inspection.getInspectionType() != null ? inspection.getInspectionType().name() : "INITIAL",
        inspection.getSourceInspectionId(),
        inspection.isReassignmentRequired(),
        inspection.getDeclineReason(),
        inspection.getDeclinedAt(),
        inspection.getDeclinedByInspectorId(),
        inspection.getCancellationReason(),
        inspection.getOverdueNotifiedAt(),
        inspection.getClarificationCount(),
        inspection.getAssignmentStatus() != null
            ? inspection.getAssignmentStatus().name()
            : "ACCEPTED",
        inspection.getAssignmentAcceptedAt(),
        inspection.getFlightPermitNumber(),
        inspection.getFlightPermitAuthority(),
        inspection.getFlightPermitValidFrom(),
        inspection.getFlightPermitValidTo(),
        inspection.getFlightPermitDroneSerial(),
        inspection.getFlightPermitMaxAltitudeM(),
        inspection.getFlightPermitFileSha256(),
        inspection.getFlightPermitFileSizeBytes(),
        inspection.getFlightPermitContentType(),
        inspection.getFlightPermitUploadedAt(),
        inspection.getFlightPermitUploadedBy(),
        inspection.getFlightPermitVerificationStatus().name(),
        inspection.getFlightPermitVerifiedBy(),
        verifiedByName,
        inspection.getFlightPermitVerifiedAt(),
        inspection.getFlightPermitRejectionReason(),
        inspection.getFlightPermitReviewNotes(),
        ownerCustomerName,
        ownerCustomerEmail,
        ownerCustomerPhone,
        managerName,
        managerEmail,
        managerPhone,
        inspectorAvatarUrl,
        ownerCustomerAvatarUrl,
        managerAvatarUrl,
        assetPhotoDocumentIds,
        inspectorAverageRating,
        inspectorRatingCount,
        linkedRequest != null ? linkedRequest.requestId() : null,
        asset == null ? List.of() : asset.getBoundaryPolygon(),
        quotaEvidence == null
            ? List.of()
            : InspectionMediaQuotas.progress(inspection, quotaEvidence));
  }

  private UserAccess.ActiveUser requireOrgAdmin(UUID actorId) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole(Roles.CUSTOMER)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only a customer can perform this action.");
    }
    if (actor.ownerCustomerId() == null) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Actor has no customer ownership scope.");
    }
    return actor;
  }

  private UserAccess.ActiveUser requireActive(UUID actorId) {
    return userAccess
        .findActiveUser(actorId)
        .orElseThrow(
            () -> new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not active."));
  }
}
