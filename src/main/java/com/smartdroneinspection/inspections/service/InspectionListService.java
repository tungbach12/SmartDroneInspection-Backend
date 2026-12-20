package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetDocument;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.inspections.api.dto.response.InspectionListItemResponse;
import com.smartdroneinspection.inspections.api.dto.response.InspectionPageResponse;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.InspectionReport;
import com.smartdroneinspection.inspections.domain.enums.AssignmentStatus;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.domain.enums.ReportStatus;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionReportRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.api.InspectionReportAcceptancePort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The inspection list is the entry point to MF3, so it answers two questions for every row: what
 * may the caller see, and for which customer/inspector scope.
 *
 * <p>Scope is decided from the caller, never from a query parameter. An INSPECTOR sees only the
 * inspections assigned to them, a CUSTOMER sees their own inspections, and ADMIN/MANAGER see across
 * customers. ADMIN has read-only cross-customer visibility with no write path here.
 */
@Service
public class InspectionListService {

  private static final Logger log = LoggerFactory.getLogger(InspectionListService.class);

  private static final int MAX_PAGE_SIZE = 100;

  /** createdAt is not unique, so id breaks ties and stops a row appearing on two pages. */
  private static final Sort NEWEST_FIRST =
      Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

  private final InspectionRepository inspections;
  private final InspectionReportRepository reports;
  private final UserAccess userAccess;
  private final AssetRepository assets;
  private final DroneRepository drones;
  private final Optional<InspectionReportAcceptancePort> reportAcceptancePort;
  private final FieldSessionRepository sessions;

  public InspectionListService(
      InspectionRepository inspections, InspectionReportRepository reports, UserAccess userAccess) {
    this(inspections, reports, userAccess, null, Optional.empty(), null, null);
  }

  public InspectionListService(
      InspectionRepository inspections,
      InspectionReportRepository reports,
      UserAccess userAccess,
      AssetRepository assets,
      Optional<InspectionReportAcceptancePort> reportAcceptancePort) {
    this(inspections, reports, userAccess, assets, reportAcceptancePort, null, null);
  }

  public InspectionListService(
      InspectionRepository inspections,
      InspectionReportRepository reports,
      UserAccess userAccess,
      AssetRepository assets,
      Optional<InspectionReportAcceptancePort> reportAcceptancePort,
      DroneRepository drones) {
    this(inspections, reports, userAccess, assets, reportAcceptancePort, drones, null);
  }

  @Autowired
  public InspectionListService(
      InspectionRepository inspections,
      InspectionReportRepository reports,
      UserAccess userAccess,
      AssetRepository assets,
      Optional<InspectionReportAcceptancePort> reportAcceptancePort,
      DroneRepository drones,
      FieldSessionRepository sessions) {
    this.inspections = inspections;
    this.reports = reports;
    this.userAccess = userAccess;
    this.assets = assets;
    this.drones = drones;
    this.reportAcceptancePort =
        reportAcceptancePort != null ? reportAcceptancePort : Optional.empty();
    this.sessions = sessions;
  }

  @Transactional(readOnly = true)
  public InspectionPageResponse list(UUID actorId, int page, int pageSize) {
    return list(actorId, page, pageSize, null);
  }

  @Transactional(readOnly = true)
  public InspectionPageResponse list(UUID actorId, int page, int pageSize, String statusFilter) {
    Scope scope = requireScope(actorId);
    StatusFilter filter = StatusFilter.parse(statusFilter);
    Pageable pageable = pageRequest(page, pageSize);
    Page<Inspection> result =
        filter == StatusFilter.ALL
            ? scope.query(pageable)
            : inspections.findAll(
                Specification.where(scope.toSpecification())
                    .and(statusSpecification(filter, DemoClock.now())),
                pageable);
    logCrossTenantRead(scope, actorId, result, "inspection");
    return toPage(result, page, pageSize, scope);
  }

  /**
   * The report review list is the same rows restricted to inspections that carry a report, so a
   * reviewer never pages through field work that cannot be reviewed.
   */
  @Transactional(readOnly = true)
  public InspectionPageResponse listWithReports(UUID actorId, int page, int pageSize) {
    Scope scope = requireScope(actorId);
    Page<Inspection> result = scope.queryWithReport(pageRequest(page, pageSize));
    logCrossTenantRead(scope, actorId, result, "report");
    return toPage(result, page, pageSize, scope);
  }

  private InspectionPageResponse toPage(
      Page<Inspection> result, int page, int pageSize, Scope scope) {
    int safePage = Math.max(page, 1);
    int safePageSize = clampPageSize(pageSize);
    List<Inspection> content = result.getContent();
    Instant now = DemoClock.now();
    Map<UUID, InspectionReport> reportByInspection = reportsFor(content);
    Map<UUID, FieldSession> latestSessionByInspection = sessionsFor(content);
    Map<UUID, Asset> assetById = assetsFor(content);
    Map<UUID, Drone> droneById = dronesFor(content);
    Map<UUID, InspectionReportAcceptancePort.PaymentStatusDetails> paymentByInspection =
        paymentsFor(content);
    Map<UUID, Optional<UserAccess.ActiveUser>> usersById = new HashMap<>();
    String defaultManagerName =
        content.isEmpty()
            ? null
            : userAccess.listActiveManagers().stream()
                .findFirst()
                .map(UserAccess.ActiveUser::fullName)
                .orElse(null);

    return new InspectionPageResponse(
        content.stream()
            .map(
                inspection -> {
                  Optional<UserAccess.ActiveUser> ownerCustomer =
                      resolveUser(usersById, inspection.getOwnerCustomerId());
                  Optional<UserAccess.ActiveUser> inspector =
                      resolveUser(usersById, inspection.getInspectorId());
                  FieldSession latestSession = latestSessionByInspection.get(inspection.getId());
                  String latestSessionStatus =
                      latestSession == null ? null : latestSession.getStatus();
                  boolean overdue =
                      inspection.getStatus() == InspectionStatus.SCHEDULED
                          && !inspection.isReassignmentRequired()
                          && !FieldSession.ABORTED.equals(latestSessionStatus)
                          && (inspection.getOverdueNotifiedAt() != null
                              || (inspection.getPlannedEndAt() != null
                                  && inspection.getPlannedEndAt().isBefore(now)));
                  return toItem(
                      inspection,
                      reportByInspection.get(inspection.getId()),
                      pendingAction(inspection, reportByInspection.get(inspection.getId())),
                      assetById.get(inspection.getAssetId()),
                      inspection.getDroneId() == null
                          ? null
                          : droneById.get(inspection.getDroneId()),
                      paymentByInspection.get(inspection.getId()),
                      ownerCustomer.map(UserAccess.ActiveUser::fullName).orElse(null),
                      inspector.map(UserAccess.ActiveUser::fullName).orElse(null),
                      defaultManagerName,
                      ownerCustomer.map(UserAccess.ActiveUser::avatarUrl).orElse(null),
                      inspector.map(UserAccess.ActiveUser::avatarUrl).orElse(null),
                      overdue,
                      latestSessionStatus);
                })
            .toList(),
        safePage,
        safePageSize,
        result.getTotalElements(),
        result.getTotalPages());
  }

  private Optional<UserAccess.ActiveUser> resolveUser(
      Map<UUID, Optional<UserAccess.ActiveUser>> cache, UUID userId) {
    if (userId == null) {
      return Optional.empty();
    }
    return cache.computeIfAbsent(userId, userAccess::findUser);
  }

  private Map<UUID, Drone> dronesFor(List<Inspection> pageRows) {
    if (pageRows.isEmpty() || drones == null) {
      return Map.of();
    }
    List<UUID> droneIds =
        pageRows.stream().map(Inspection::getDroneId).filter(Objects::nonNull).distinct().toList();
    if (droneIds.isEmpty()) {
      return Map.of();
    }
    Map<UUID, Drone> byId = new HashMap<>();
    for (Drone drone : drones.findAllById(droneIds)) {
      byId.put(drone.getId(), drone);
    }
    return byId;
  }

  private Map<UUID, Asset> assetsFor(List<Inspection> pageRows) {
    if (pageRows.isEmpty() || assets == null) {
      return Map.of();
    }
    List<UUID> assetIds =
        pageRows.stream().map(Inspection::getAssetId).filter(Objects::nonNull).distinct().toList();
    if (assetIds.isEmpty()) {
      return Map.of();
    }
    Map<UUID, Asset> byId = new HashMap<>();
    List<Asset> detailed = assets.findDetailedByIdIn(assetIds);
    Iterable<Asset> loaded =
        detailed != null && !detailed.isEmpty() ? detailed : assets.findAllById(assetIds);
    for (Asset asset : loaded) {
      byId.put(asset.getId(), asset);
    }
    return byId;
  }

  private static UUID firstAssetPhotoId(Asset asset) {
    if (asset == null || asset.getDocuments() == null) {
      return null;
    }
    return asset.getDocuments().stream()
        .filter(
            doc ->
                doc.getId() != null
                    && doc.getContentType() != null
                    && doc.getContentType().startsWith("image/"))
        .sorted(
            java.util.Comparator.comparing(
                doc -> !"ASSET_PHOTO".equalsIgnoreCase(doc.getDocumentType())))
        .map(AssetDocument::getId)
        .findFirst()
        .orElse(null);
  }

  private Map<UUID, InspectionReportAcceptancePort.PaymentStatusDetails> paymentsFor(
      List<Inspection> pageRows) {
    if (pageRows.isEmpty() || reportAcceptancePort.isEmpty()) {
      return Map.of();
    }
    List<UUID> inspectionIds =
        pageRows.stream().map(Inspection::getId).filter(Objects::nonNull).distinct().toList();
    return reportAcceptancePort.get().getPaymentStatuses(inspectionIds);
  }

  /** The one decision the organization administrator is being asked for on this inspection. */
  private String pendingAction(Inspection inspection, InspectionReport report) {
    if (report != null) {
      ReportStatus reportStatus = report.getStatus();
      if (reportStatus == ReportStatus.SUBMITTED || reportStatus == ReportStatus.APPROVED) {
        return "REPORT_REVIEW";
      }
    }
    return "NONE";
  }

  /**
   * Report rows for one page of inspections only. Reading every report to decorate one page would
   * turn a bounded query into an N-plus-1 problem; this finds the latest version for each id.
   */
  private Map<UUID, InspectionReport> reportsFor(List<Inspection> pageRows) {
    if (pageRows.isEmpty()) {
      return Map.of();
    }
    List<UUID> inspectionIds = pageRows.stream().map(Inspection::getId).toList();
    List<InspectionReport> allVersions =
        reports.findByInspectionIdInOrderByVersionNoDesc(inspectionIds);
    Map<UUID, InspectionReport> latest = new HashMap<>();
    for (InspectionReport version : allVersions) {
      latest.merge(
          version.getInspectionId(),
          version,
          (existing, incoming) ->
              incoming.getVersionNo() > existing.getVersionNo() ? incoming : existing);
    }
    return latest;
  }

  private Map<UUID, FieldSession> sessionsFor(List<Inspection> pageRows) {
    if (pageRows.isEmpty() || sessions == null) {
      return Map.of();
    }
    List<UUID> inspectionIds = pageRows.stream().map(Inspection::getId).toList();
    Map<UUID, FieldSession> latest = new HashMap<>();
    for (FieldSession session : sessions.findByInspectionIdInOrderByCreatedAtAsc(inspectionIds)) {
      latest.put(session.getInspectionId(), session);
    }
    return latest;
  }

  private InspectionListItemResponse toItem(
      Inspection inspection,
      InspectionReport report,
      String pendingAction,
      Asset asset,
      Drone drone,
      InspectionReportAcceptancePort.PaymentStatusDetails payment,
      String ownerCustomerName,
      String inspectorName,
      String managerName,
      String ownerCustomerAvatarUrl,
      String inspectorAvatarUrl,
      boolean overdue,
      String latestSessionStatus) {
    String objective =
        payment != null && payment.requestDescription() != null
            ? payment.requestDescription()
            : null;
    return new InspectionListItemResponse(
        inspection.getId(),
        inspection.getOwnerCustomerId(),
        inspection.getAssetId(),
        inspection.getInspectorId(),
        inspection.getStatus().name(),
        inspection.getPlannedStartAt(),
        inspection.getPlannedEndAt(),
        inspection.getCreatedAt(),
        inspection.getUpdatedAt(),
        report == null ? null : report.getId(),
        report == null || report.getStatus() == null ? null : report.getStatus().name(),
        report == null ? null : report.getVersionNo(),
        pendingAction,
        inspection.getInspectionType() != null ? inspection.getInspectionType().name() : "INITIAL",
        objective,
        asset == null ? null : asset.getName(),
        asset == null ? null : asset.getCode(),
        asset == null ? null : asset.getLocationText(),
        payment == null ? null : payment.reportAccepted(),
        payment == null ? null : payment.paymentStatus(),
        payment == null ? null : payment.amount(),
        payment == null ? null : payment.commissionRate(),
        payment == null ? null : payment.commissionAmount(),
        payment == null ? null : payment.inspectorNetPayout(),
        payment == null ? null : payment.payoutStatus(),
        payment == null ? null : payment.paymentMethod(),
        inspection.isReassignmentRequired(),
        inspection.getOverdueNotifiedAt(),
        inspection.getAssignmentStatus() != null
            ? inspection.getAssignmentStatus().name()
            : "ACCEPTED",
        inspection.getAssignmentAcceptedAt(),
        inspection.getFlightPermitVerificationStatus().name(),
        inspection.getSourceInspectionId(),
        ownerCustomerName,
        inspectorName,
        managerName,
        drone == null ? null : drone.getModel(),
        drone == null ? null : drone.getSerialNumber(),
        ownerCustomerAvatarUrl,
        inspectorAvatarUrl,
        overdue,
        latestSessionStatus,
        firstAssetPhotoId(asset));
  }

  private Scope requireScope(UUID actorId) {
    UserAccess.ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.UNAUTHORIZED,
                        "ACCOUNT_INACTIVE",
                        "Authentication is required."));

    if (actor.hasRole(Roles.ADMIN) || actor.hasRole(Roles.MANAGER)) {
      return new Scope.PlatformAdmin(inspections);
    }
    UUID ownerCustomerId = actor.ownerCustomerId();
    if (actor.hasRole("CUSTOMER")) {
      if (ownerCustomerId == null) {
        throw new BusinessException(
            HttpStatus.FORBIDDEN, "FORBIDDEN", "The user has no customer ownership scope.");
      }
      return new Scope.CustomerScope(ownerCustomerId, inspections);
    }
    if (actor.hasRole("INSPECTOR")) {
      return new Scope.Inspector(ownerCustomerId, actor.id(), inspections);
    }
    throw new BusinessException(
        HttpStatus.FORBIDDEN, "FORBIDDEN", "The user has no permission to view inspections.");
  }

  private static Pageable pageRequest(int page, int pageSize) {
    int safePage = Math.max(page, 1);
    return PageRequest.of(safePage - 1, clampPageSize(pageSize), NEWEST_FIRST);
  }

  private static int clampPageSize(int pageSize) {
    return Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
  }

  private void logCrossTenantRead(
      Scope scope, UUID actorId, Page<Inspection> result, String subject) {
    if (scope instanceof Scope.PlatformAdmin) {
      log.info(
          "Platform admin {} read page {} of cross-tenant {} list ({} rows)",
          actorId,
          result.getNumber() + 1,
          subject,
          result.getNumberOfElements());
    }
  }

  private static Specification<Inspection> statusSpecification(StatusFilter filter, Instant now) {
    return (root, query, builder) -> {
      return switch (filter) {
        case ALL -> builder.conjunction();
        case SCHEDULED -> builder.equal(root.get("status"), InspectionStatus.SCHEDULED);
        case IN_PROGRESS -> builder.equal(root.get("status"), InspectionStatus.IN_PROGRESS);
        case FIELD_COMPLETED -> builder.equal(root.get("status"), InspectionStatus.FIELD_COMPLETED);
        case COMPLETED -> builder.equal(root.get("status"), InspectionStatus.COMPLETED);
        case CANCELLED -> builder.equal(root.get("status"), InspectionStatus.CANCELLED);
        case UNDER_REVIEW -> {
          Subquery<UUID> submittedReport = query.subquery(UUID.class);
          Root<InspectionReport> reportRoot = submittedReport.from(InspectionReport.class);
          submittedReport
              .select(reportRoot.get("id"))
              .where(
                  builder.equal(reportRoot.get("inspectionId"), root.get("id")),
                  builder.equal(reportRoot.get("status"), ReportStatus.SUBMITTED));
          yield builder.or(
              builder.equal(root.get("status"), InspectionStatus.UNDER_REVIEW),
              builder.exists(submittedReport));
        }
        case REASSIGNMENT_REQUIRED ->
            builder.and(
                root.get("status").in(InspectionStatus.SCHEDULED, InspectionStatus.FIELD_COMPLETED),
                builder.equal(root.get("assignmentStatus"), AssignmentStatus.DECLINED));
        case PENDING_ACCEPTANCE ->
            builder.and(
                root.get("status").in(InspectionStatus.SCHEDULED, InspectionStatus.FIELD_COMPLETED),
                builder.equal(root.get("assignmentStatus"), AssignmentStatus.PENDING_ACCEPTANCE));
        case SESSION_ABORTED ->
            builder.and(
                root.get("status").in(InspectionStatus.SCHEDULED, InspectionStatus.FIELD_COMPLETED),
                latestSessionIsAborted(root, query, builder));
        case OVERDUE -> {
          Predicate pastWindow =
              builder.and(
                  builder.isNotNull(root.get("plannedEndAt")),
                  builder.lessThan(root.get("plannedEndAt"), now));
          yield builder.and(
              builder.equal(root.get("status"), InspectionStatus.SCHEDULED),
              builder.notEqual(root.get("assignmentStatus"), AssignmentStatus.DECLINED),
              builder.or(builder.isNotNull(root.get("overdueNotifiedAt")), pastWindow),
              builder.not(latestSessionIsAborted(root, query, builder)));
        }
      };
    };
  }

  private static Predicate latestSessionIsAborted(
      Root<Inspection> root, CriteriaQuery<?> query, CriteriaBuilder builder) {
    Subquery<Instant> maxCreatedAt = query.subquery(Instant.class);
    Root<FieldSession> latest = maxCreatedAt.from(FieldSession.class);
    maxCreatedAt
        .select(builder.greatest(latest.<Instant>get("createdAt")))
        .where(builder.equal(latest.get("inspectionId"), root.get("id")));

    Subquery<UUID> abortedLatest = query.subquery(UUID.class);
    Root<FieldSession> fs = abortedLatest.from(FieldSession.class);
    abortedLatest
        .select(fs.get("id"))
        .where(
            builder.equal(fs.get("inspectionId"), root.get("id")),
            builder.equal(fs.get("status"), FieldSession.ABORTED),
            builder.equal(fs.get("createdAt"), maxCreatedAt));
    return builder.exists(abortedLatest);
  }

  private enum StatusFilter {
    ALL,
    OVERDUE,
    REASSIGNMENT_REQUIRED,
    PENDING_ACCEPTANCE,
    SESSION_ABORTED,
    SCHEDULED,
    IN_PROGRESS,
    FIELD_COMPLETED,
    UNDER_REVIEW,
    COMPLETED,
    CANCELLED;

    static StatusFilter parse(String raw) {
      if (raw == null || raw.isBlank()) {
        return ALL;
      }
      try {
        return StatusFilter.valueOf(raw.trim().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException ex) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "INVALID_STATUS_FILTER",
            "Unsupported inspection status filter: " + raw);
      }
    }
  }

  private sealed interface Scope {

    Page<Inspection> query(Pageable pageable);

    Page<Inspection> queryWithReport(Pageable pageable);

    Specification<Inspection> toSpecification();

    record PlatformAdmin(InspectionRepository repository) implements Scope {
      @Override
      public Page<Inspection> query(Pageable pageable) {
        return repository.findAll(pageable);
      }

      @Override
      public Page<Inspection> queryWithReport(Pageable pageable) {
        return repository.findWithReport(pageable);
      }

      @Override
      public Specification<Inspection> toSpecification() {
        return (root, query, builder) -> builder.conjunction();
      }
    }

    record CustomerScope(UUID ownerCustomerId, InspectionRepository repository) implements Scope {
      @Override
      public Page<Inspection> query(Pageable pageable) {
        return repository.findByOwnerCustomerId(ownerCustomerId, pageable);
      }

      @Override
      public Page<Inspection> queryWithReport(Pageable pageable) {
        return repository.findWithReportByOwnerCustomerId(ownerCustomerId, pageable);
      }

      @Override
      public Specification<Inspection> toSpecification() {
        return (root, query, builder) ->
            builder.equal(root.get("ownerCustomerId"), ownerCustomerId);
      }
    }

    record Inspector(UUID ownerCustomerId, UUID inspectorId, InspectionRepository repository)
        implements Scope {
      @Override
      public Page<Inspection> query(Pageable pageable) {
        return repository.findByInspectorId(inspectorId, pageable);
      }

      @Override
      public Page<Inspection> queryWithReport(Pageable pageable) {
        return repository.findWithReportByInspectorId(inspectorId, pageable);
      }

      @Override
      public Specification<Inspection> toSpecification() {
        return (root, query, builder) -> builder.equal(root.get("inspectorId"), inspectorId);
      }
    }
  }
}
