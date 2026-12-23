package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.enums.AssetStatus;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.contracts.api.dto.request.AcceptServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.request.AssignOccurrenceRequest;
import com.smartdroneinspection.contracts.api.dto.request.CancelOccurrenceRefundRequest;
import com.smartdroneinspection.contracts.api.dto.request.CollectionPlanRequest;
import com.smartdroneinspection.contracts.api.dto.request.CompleteOccurrenceRefundRequest;
import com.smartdroneinspection.contracts.api.dto.request.ConfirmOccurrencePaymentRequest;
import com.smartdroneinspection.contracts.api.dto.request.CreateServiceRequest;
import com.smartdroneinspection.contracts.api.dto.request.EvaluatePartnerCandidatesRequest;
import com.smartdroneinspection.contracts.api.dto.request.IssueServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.request.ReconcileRefundAllocationRequest;
import com.smartdroneinspection.contracts.api.dto.request.RecordInspectorPayoutAdvanceRequest;
import com.smartdroneinspection.contracts.api.dto.request.RecordInspectorReceivableRecoveryRequest;
import com.smartdroneinspection.contracts.api.dto.request.RecordOccurrencePayoutRequest;
import com.smartdroneinspection.contracts.api.dto.response.AdminInvoiceResponse;
import com.smartdroneinspection.contracts.api.dto.response.CashLedgerResponse;
import com.smartdroneinspection.contracts.api.dto.response.CollectionResponse;
import com.smartdroneinspection.contracts.api.dto.response.ContractDepositHistoryItemResponse;
import com.smartdroneinspection.contracts.api.dto.response.ContractDepositPolicyResponse;
import com.smartdroneinspection.contracts.api.dto.response.FinanceHistoryItemResponse;
import com.smartdroneinspection.contracts.api.dto.response.FinanceHistoryPageResponse;
import com.smartdroneinspection.contracts.api.dto.response.ManagerFinanceHistoryResponse;
import com.smartdroneinspection.contracts.api.dto.response.OccurrenceFinanceResponse;
import com.smartdroneinspection.contracts.api.dto.response.PartnerCandidatePageResponse;
import com.smartdroneinspection.contracts.api.dto.response.PartnerCandidateResponse;
import com.smartdroneinspection.contracts.api.dto.response.SepayPaymentLinkResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceManagerContactResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestMessageResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestOccurrenceResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestQuoteResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestSchedulingPolicyResponse;
import com.smartdroneinspection.contracts.api.dto.response.VnPayPaymentLinkResponse;
import com.smartdroneinspection.contracts.domain.InspectionFinanceSettings;
import com.smartdroneinspection.contracts.domain.ServiceRefund;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequestAsset;
import com.smartdroneinspection.contracts.domain.ServiceRequestMessage;
import com.smartdroneinspection.contracts.domain.ServiceRequestMessageAttachment;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuoteItem;
import com.smartdroneinspection.contracts.events.ContractDepositSettledEvent;
import com.smartdroneinspection.contracts.events.CustomerReportAcceptedEvent;
import com.smartdroneinspection.contracts.events.InspectorPayoutSettledEvent;
import com.smartdroneinspection.contracts.events.InspectorReceivableRecoveryEvent;
import com.smartdroneinspection.contracts.events.OccurrenceRefundEvent;
import com.smartdroneinspection.contracts.events.PaymentOverdueEvent.AdvanceStatus;
import com.smartdroneinspection.contracts.events.PaymentSettledEvent;
import com.smartdroneinspection.contracts.events.ServiceQuoteAcceptedEvent;
import com.smartdroneinspection.contracts.events.ServiceQuoteSavedEvent;
import com.smartdroneinspection.contracts.events.ServiceRequestCancelledEvent;
import com.smartdroneinspection.contracts.events.ServiceRequestCreatedEvent;
import com.smartdroneinspection.contracts.events.ServiceRequestManagerChangedEvent;
import com.smartdroneinspection.contracts.events.SignedContractUploadedEvent;
import com.smartdroneinspection.contracts.gateway.SepayGateway;
import com.smartdroneinspection.contracts.gateway.VnPayGateway;
import com.smartdroneinspection.contracts.repository.InspectorReceivableRepository;
import com.smartdroneinspection.contracts.repository.ServiceRefundRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestAssetRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestMessageAttachmentRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestMessageRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteItemRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.inspections.spi.InspectionItemRequirement;
import com.smartdroneinspection.inspections.spi.InspectionReportAccess;
import com.smartdroneinspection.inspections.spi.Mf2InspectionAssignment;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.api.InspectionPaymentGate;
import com.smartdroneinspection.shared.api.InspectionReportAcceptancePort;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import com.smartdroneinspection.shared.api.PlatformAuditPort;
import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.shared.storage.ChatAttachmentValidator;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.users.UserAccess;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ContractWorkflowService
    implements InspectionPaymentGate, InspectionReportAcceptancePort {

  static final long MAX_CONTRACT_SIZE_BYTES = 10L * 1024 * 1024;
  private static final String STORAGE_UNAVAILABLE = "STORAGE_UNAVAILABLE";
  private static final String REQUEST_NOT_FOUND = "REQUEST_NOT_FOUND";
  private static final String REQUEST_NOT_FOUND_DETAIL = "Service request not found";
  private static final String CUSTOMER_PAYMENT_REQUIRED_DETAIL =
      "Customer must pay the outstanding balance before Inspector payout.";
  private static final Set<String> ALLOWED_CONTRACT_TYPES =
      Set.of(
          "application/pdf",
          "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
          "image/jpeg",
          "image/png");
  private static final String DOCX_CONTENT_TYPE =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  private static final Set<String> ALLOWED_MESSAGE_ATTACHMENT_TYPES =
      Set.of("image/png", "image/jpeg", "image/webp", "application/pdf", DOCX_CONTENT_TYPE);

  private final ServiceRequestRepository requests;
  private final ServiceRequestMessageRepository messages;
  private Optional<ServiceRequestMessageAttachmentRepository> messageAttachments = Optional.empty();
  private final ServiceRequestQuoteRepository quotes;
  private final ServiceRequestOccurrenceRepository occurrences;
  private final AssetRepository assets;
  private final UserAccess users;
  private final Mf2ActorPolicy actorPolicy;
  private final PartnerRegistryService partners;
  private final Mf2InspectionAssignment assignment;
  private final Optional<EvidenceObjectStore> objectStore;
  private final InspectionFinanceSettingsService financeSettingsService;
  private final Optional<InspectionReportAccess> reportAccess;
  private final SepayGateway sepayGateway;
  private final VnPayGateway vnPayGateway;
  private final JdbcTemplate jdbcTemplate;
  private java.util.function.Supplier<PaymentPolicy> paymentPolicy = PaymentPolicy::defaults;

  @Autowired
  void setPaymentPolicies(PaymentPolicyService policies) {
    paymentPolicy = policies::current;
  }

  private final ApplicationEventPublisher events;
  private Optional<ServiceRefundRepository> refundRepository = Optional.empty();
  private Optional<InspectorReceivableRepository> receivables = Optional.empty();
  private Optional<PlatformOperationsPolicyPort> operationsSettings = Optional.empty();
  private Optional<MediaCompressionPolicyPort> mediaPolicyPort = Optional.empty();
  private Optional<PlatformAuditPort> auditPort = Optional.empty();
  private Optional<ServiceRequestAssetRepository> requestAssets = Optional.empty();
  private Optional<ServiceRequestQuoteItemRepository> quoteItems = Optional.empty();
  private PaymentDueProperties paymentDueProperties = new PaymentDueProperties();

  @Value("${app.payment.mock-enabled:false}")
  private boolean mockPaymentEnabled;

  @Autowired
  public ContractWorkflowService(
      ServiceRequestRepository requests,
      ServiceRequestMessageRepository messages,
      ServiceRequestQuoteRepository quotes,
      ServiceRequestOccurrenceRepository occurrences,
      AssetRepository assets,
      UserAccess users,
      Mf2ActorPolicy actorPolicy,
      PartnerRegistryService partners,
      Mf2InspectionAssignment assignment,
      Optional<EvidenceObjectStore> objectStore,
      InspectionFinanceSettingsService financeSettingsService,
      Optional<InspectionReportAccess> reportAccess,
      SepayGateway sepayGateway,
      VnPayGateway vnPayGateway,
      JdbcTemplate jdbcTemplate,
      ApplicationEventPublisher events) {
    this.requests = requests;
    this.messages = messages;
    this.quotes = quotes;
    this.occurrences = occurrences;
    this.assets = assets;
    this.users = users;
    this.actorPolicy = actorPolicy;
    this.partners = partners;
    this.assignment = assignment;
    this.objectStore = objectStore;
    this.financeSettingsService = financeSettingsService;
    this.reportAccess = reportAccess;
    this.sepayGateway = sepayGateway;
    this.vnPayGateway = vnPayGateway;
    this.jdbcTemplate = jdbcTemplate;
    this.events = events;
  }

  public ContractWorkflowService(
      ServiceRequestRepository requests,
      ServiceRequestMessageRepository messages,
      ServiceRequestQuoteRepository quotes,
      ServiceRequestOccurrenceRepository occurrences,
      AssetRepository assets,
      UserAccess users,
      Mf2ActorPolicy actorPolicy,
      PartnerRegistryService partners,
      Mf2InspectionAssignment assignment,
      Optional<EvidenceObjectStore> objectStore,
      InspectionFinanceSettingsService financeSettingsService,
      Optional<InspectionReportAccess> reportAccess,
      SepayGateway sepayGateway,
      VnPayGateway vnPayGateway,
      JdbcTemplate jdbcTemplate) {
    this(
        requests,
        messages,
        quotes,
        occurrences,
        assets,
        users,
        actorPolicy,
        partners,
        assignment,
        objectStore,
        financeSettingsService,
        reportAccess,
        sepayGateway,
        vnPayGateway,
        jdbcTemplate,
        null);
  }

  @Autowired
  void setMessageAttachments(
      Optional<ServiceRequestMessageAttachmentRepository> messageAttachments) {
    this.messageAttachments = messageAttachments != null ? messageAttachments : Optional.empty();
  }

  @Autowired
  void setRefundRepository(Optional<ServiceRefundRepository> refundRepository) {
    this.refundRepository = refundRepository != null ? refundRepository : Optional.empty();
  }

  @Autowired
  void setReceivables(Optional<InspectorReceivableRepository> receivables) {
    this.receivables = receivables != null ? receivables : Optional.empty();
  }

  @Autowired
  void setOperationsSettings(Optional<PlatformOperationsPolicyPort> operationsSettings) {
    this.operationsSettings = operationsSettings != null ? operationsSettings : Optional.empty();
  }

  @Autowired
  void setMediaPolicyPort(Optional<MediaCompressionPolicyPort> mediaPolicyPort) {
    this.mediaPolicyPort = mediaPolicyPort != null ? mediaPolicyPort : Optional.empty();
  }

  @Autowired
  void setAuditPort(Optional<PlatformAuditPort> auditPort) {
    this.auditPort = auditPort != null ? auditPort : Optional.empty();
  }

  @Autowired
  void setRequestAssets(Optional<ServiceRequestAssetRepository> requestAssets) {
    this.requestAssets = requestAssets != null ? requestAssets : Optional.empty();
  }

  @Autowired
  void setQuoteItems(Optional<ServiceRequestQuoteItemRepository> quoteItems) {
    this.quoteItems = quoteItems != null ? quoteItems : Optional.empty();
  }

  @Autowired
  void setPaymentDueProperties(PaymentDueProperties paymentDueProperties) {
    this.paymentDueProperties =
        paymentDueProperties != null ? paymentDueProperties : new PaymentDueProperties();
  }

  public ContractWorkflowService(
      ServiceRequestRepository requests,
      ServiceRequestMessageRepository messages,
      ServiceRequestQuoteRepository quotes,
      ServiceRequestOccurrenceRepository occurrences,
      AssetRepository assets,
      UserAccess users,
      Mf2ActorPolicy actorPolicy,
      PartnerRegistryService partners,
      Mf2InspectionAssignment assignment,
      Optional<EvidenceObjectStore> objectStore,
      InspectionFinanceSettingsService financeSettingsService,
      Optional<InspectionReportAccess> reportAccess,
      SepayGateway sepayGateway,
      VnPayGateway vnPayGateway) {
    this(
        requests,
        messages,
        quotes,
        occurrences,
        assets,
        users,
        actorPolicy,
        partners,
        assignment,
        objectStore,
        financeSettingsService,
        reportAccess,
        sepayGateway,
        vnPayGateway,
        null);
  }

  public ContractWorkflowService(
      ServiceRequestRepository requests,
      ServiceRequestMessageRepository messages,
      ServiceRequestQuoteRepository quotes,
      ServiceRequestOccurrenceRepository occurrences,
      AssetRepository assets,
      UserAccess users,
      Mf2ActorPolicy actorPolicy,
      PartnerRegistryService partners,
      Mf2InspectionAssignment assignment,
      Optional<EvidenceObjectStore> objectStore,
      InspectionFinanceSettingsService financeSettingsService,
      Optional<InspectionReportAccess> reportAccess,
      SepayGateway sepayGateway) {
    this(
        requests,
        messages,
        quotes,
        occurrences,
        assets,
        users,
        actorPolicy,
        partners,
        assignment,
        objectStore,
        financeSettingsService,
        reportAccess,
        sepayGateway,
        new DisabledVnPayGatewayDummy(),
        null);
  }

  public ContractWorkflowService(
      ServiceRequestRepository requests,
      ServiceRequestMessageRepository messages,
      ServiceRequestQuoteRepository quotes,
      ServiceRequestOccurrenceRepository occurrences,
      AssetRepository assets,
      UserAccess users,
      Mf2ActorPolicy actorPolicy,
      PartnerRegistryService partners,
      Mf2InspectionAssignment assignment,
      Optional<EvidenceObjectStore> objectStore,
      InspectionFinanceSettingsService financeSettingsService,
      Optional<InspectionReportAccess> reportAccess) {
    this(
        requests,
        messages,
        quotes,
        occurrences,
        assets,
        users,
        actorPolicy,
        partners,
        assignment,
        objectStore,
        financeSettingsService,
        reportAccess,
        new DisabledSepayGatewayDummy(),
        new DisabledVnPayGatewayDummy(),
        null);
  }

  public ContractWorkflowService(
      ServiceRequestRepository requests,
      ServiceRequestMessageRepository messages,
      ServiceRequestQuoteRepository quotes,
      ServiceRequestOccurrenceRepository occurrences,
      AssetRepository assets,
      UserAccess users,
      Mf2ActorPolicy actorPolicy,
      PartnerRegistryService partners,
      Mf2InspectionAssignment assignment,
      Optional<EvidenceObjectStore> objectStore) {
    this(
        requests,
        messages,
        quotes,
        occurrences,
        assets,
        users,
        actorPolicy,
        partners,
        assignment,
        objectStore,
        new InspectionFinanceSettingsService(null, users, new PaymentDueProperties()),
        Optional.empty(),
        new DisabledSepayGatewayDummy(),
        new DisabledVnPayGatewayDummy(),
        null);
  }

  @Transactional
  public ServiceRequestResponse create(UUID actorId, CreateServiceRequest input) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.CUSTOMER);
    Instant now = DemoClock.now();
    int restrictionDays = paymentPolicy.get().restrictionDays();
    for (var due : occurrences.findPendingOrDueByCustomer(actor.ownerCustomerId())) {
      if (PaymentDueExpiryService.daysOverdue(due, now) >= restrictionDays) {
        throw failure(
            HttpStatus.CONFLICT,
            "CUSTOMER_BALANCE_OVERDUE",
            "Please pay all balances overdue by "
                + restrictionDays
                + " days or more before creating a new inspection request.");
      }
    }
    UUID sourceInspectionId = input.sourceInspectionId();
    List<UUID> targetAssetIds = input.resolvedAssetIds();
    if (targetAssetIds.isEmpty()) {
      throw failure(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", "At least one asset is required");
    }
    if (sourceInspectionId != null && targetAssetIds.size() > 1) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "REQUEST_INVALID",
          "Re-inspection requests must target a single asset");
    }
    List<Asset> selectedAssets = new java.util.ArrayList<>(targetAssetIds.size());
    for (UUID targetAssetId : targetAssetIds) {
      Asset candidateAsset =
          (sourceInspectionId == null
                  ? assets.findByIdAndOwnerCustomerId(targetAssetId, actor.ownerCustomerId())
                  : assets.findWithLockByIdAndOwnerCustomerId(
                      targetAssetId, actor.ownerCustomerId()))
              .filter(value -> value.getStatus() != AssetStatus.RETIRED)
              .orElseThrow(
                  () -> failure(HttpStatus.NOT_FOUND, "ASSET_NOT_FOUND", "Asset not found"));
      if (sourceInspectionId != null) {
        assignment.validateReinspectionSource(
            actor.ownerCustomerId(), candidateAsset.getId(), sourceInspectionId);
      }
      if (requests.existsActiveRequestForAsset(
          actor.ownerCustomerId(),
          candidateAsset.getId(),
          sourceInspectionId == null,
          sourceInspectionId)) {
        if (sourceInspectionId != null) {
          throw failure(
              HttpStatus.CONFLICT,
              "REINSPECTION_ALREADY_OPEN",
              "An active re-inspection request already exists for this source inspection");
        }
        throw failure(
            HttpStatus.CONFLICT,
            "DUPLICATE_ACTIVE_REQUEST",
            "This asset already has an active service request in progress");
      }
      selectedAssets.add(candidateAsset);
    }
    Asset asset = selectedAssets.getFirst();
    LocalTime start = input.windowStart() == null ? LocalTime.of(8, 0) : input.windowStart();
    LocalTime end = input.windowEnd() == null ? LocalTime.of(17, 0) : input.windowEnd();
    ZoneId customerZone;
    try {
      customerZone = ZoneId.of(input.timezone());
    } catch (java.time.DateTimeException exception) {
      throw failure(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", "Customer timezone is invalid");
    }
    LocalDate customerToday = DemoClock.today(ZoneId.of("Asia/Ho_Chi_Minh"));
    int leadDays = resolveServiceRequestLeadDays();
    LocalDate minimumStartDate = customerToday.plusDays(leadDays);
    if (input.requestedFrom() == null || input.requestedFrom().isBefore(minimumStartDate)) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "REQUEST_TOO_SOON",
          "The first inspection date must be at least "
              + leadDays
              + " days from today to allow contract and flight-permit processing");
    }

    LocalDate requestedUntil;
    if (input.requestType() == RequestType.ONE_TIME) {
      requestedUntil = input.requestedFrom();
    } else if (input.occurrenceCount() != null) {
      if (input.occurrenceCount() < 2 || input.occurrenceCount() > 100) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "A recurring request must contain between 2 and 100 occurrences");
      }
      requestedUntil =
          recurrenceDate(
              input.recurrenceUnit(),
              input.recurrenceInterval(),
              input.requestedFrom(),
              input.occurrenceCount() - 1);
    } else if (input.recurrenceEndDate() != null) {
      requestedUntil = input.recurrenceEndDate();
      int estimatedCount = 0;
      for (int index = 0; index < 101; index++) {
        LocalDate occurrenceDate =
            recurrenceDate(
                input.recurrenceUnit(), input.recurrenceInterval(), input.requestedFrom(), index);
        if (occurrenceDate.isAfter(requestedUntil)) break;
        estimatedCount++;
      }
      if (estimatedCount < 2 || estimatedCount > 100) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "A recurring request must contain between 2 and 100 occurrences before its end date");
      }
    } else {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "REQUEST_INVALID",
          "A recurring request requires an occurrence count or recurrence end date");
    }

    String description = input.description();
    if (!StringUtils.hasText(description)) {
      String cadence =
          input.requestType() == RequestType.ONE_TIME
              ? "Inspection"
              : input.recurrenceInterval() != null && input.recurrenceInterval() == 1
                  ? "Monthly inspection"
                  : "Every " + input.recurrenceInterval() + "-month inspection";
      String descriptionPrefix =
          selectedAssets.size() > 1 ? selectedAssets.size() + " buildings" : asset.getName();
      description = descriptionPrefix + " · " + cadence;
    }

    ServiceRequest request;
    try {
      request =
          new ServiceRequest(
              actor.ownerCustomerId(),
              asset.getId(),
              actor.id(),
              description,
              input.requestedFrom(),
              requestedUntil,
              input.timezone(),
              start,
              end,
              input.requestType(),
              input.recurrenceUnit(),
              input.recurrenceInterval(),
              input.occurrenceCount(),
              input.recurrenceEndDate(),
              input.sourceInspectionId());
    } catch (IllegalArgumentException | ArithmeticException exception) {
      throw failure(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", exception.getMessage());
    }
    request.markCustomerOwned(actor.id());
    ServiceRequest saved = requests.saveAndFlush(request);
    if (requestAssets != null && requestAssets.isPresent()) {
      List<ServiceRequestAsset> links = new java.util.ArrayList<>(selectedAssets.size());
      for (int i = 0; i < selectedAssets.size(); i++) {
        links.add(new ServiceRequestAsset(saved.getId(), selectedAssets.get(i).getId(), i));
      }
      requestAssets.get().saveAll(links);
      requestAssets.get().flush();
    }
    if (events != null) {
      events.publishEvent(
          new ServiceRequestCreatedEvent(
              saved.getId(),
              saved.getOwnerCustomerId(),
              saved.getDescription(),
              saved.getRequestedFrom()));
    }
    return toResponse(saved);
  }

  @Transactional(readOnly = true)
  public ServiceRequestSchedulingPolicyResponse getSchedulingPolicy(UUID actorId) {
    requireActor(actorId, null);
    return new ServiceRequestSchedulingPolicyResponse(resolveServiceRequestLeadDays());
  }

  @Transactional(readOnly = true)
  public ContractDepositPolicyResponse getDepositPolicy(UUID actorId) {
    requireActor(actorId, null);
    return new ContractDepositPolicyResponse(resolveCurrentDepositRate());
  }

  private BigDecimal resolveCurrentDepositRate() {
    return financeSettingsService != null
        ? financeSettingsService.getCurrentDepositRate()
        : InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE;
  }

  private int resolveServiceRequestLeadDays() {
    return operationsSettings
        .map(PlatformOperationsPolicyPort::getServiceRequestLeadDays)
        .orElse(PlatformOperationsPolicyPort.DEFAULT_SERVICE_REQUEST_LEAD_DAYS);
  }

  @Transactional(readOnly = true)
  public List<ServiceRequestResponse> list(UUID actorId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.CUSTOMER) {
      List<ServiceRequest> customerRequests =
          requests.findByOwnerCustomerIdOrderByCreatedAtDesc(actor.ownerCustomerId());
      Map<UUID, Asset> assetById = loadAssetMap(customerRequests);
      return customerRequests.stream()
          .map(
              request ->
                  toResponse(request, true, null, true, null, assetById.get(request.getAssetId()))
                      .forCustomer())
          .toList();
    }
    if (actor.hasRole(Roles.ADMIN)) {
      return requests.findAllByOrderByCreatedAtDesc().stream()
          .map(this::toAdminAssignmentResponse)
          .toList();
    }
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.MANAGER) {
      List<ServiceRequest> queue = requests.findManagerQueue(actor.id());
      Map<UUID, Asset> assetById = loadAssetMap(queue);
      Map<UUID, UserAccess.ActiveUser> customersById = loadRequestCustomers(queue);
      return queue.stream()
          .map(
              request ->
                  withAssignmentOptions(
                      actor,
                      toResponse(
                          request,
                          false,
                          actor,
                          request.getAssignedManagerId() != null
                              && request.getAssignedManagerId().equals(actor.id()),
                          customersById.get(request.getOwnerCustomerId()),
                          assetById.get(request.getAssetId()))))
          .toList();
    }
    throw forbidden();
  }

  @Transactional(readOnly = true)
  public ServiceRequestResponse get(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (actor.hasRole(Roles.ADMIN)) {
      // ADMIN holds only the assignment registry: a pure ADMIN has actor kind NONE, so it must be
      // resolved before requireRequestForActor rejects it, and it never gets Manager details.
      return toAdminAssignmentResponse(requireAdminRequest(actor, requestId));
    }
    boolean includeManagerContact =
        actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.CUSTOMER;
    ServiceRequest request = requireRequestForActor(actor, requestId);
    boolean isManager = actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.MANAGER;
    boolean includeManagerProfile = includeManagerContact && request.getAssignedManagerId() != null;
    boolean managerOwnsRequest = isManager && actor.id().equals(request.getAssignedManagerId());
    UserAccess.ActiveUser ownerCustomer =
        isManager ? users.findActiveUser(request.getOwnerCustomerId()).orElse(null) : null;
    ServiceRequestResponse response =
        toResponse(
            request,
            includeManagerProfile,
            isManager ? actor : null,
            includeManagerContact || managerOwnsRequest,
            ownerCustomer);
    if (includeManagerContact) {
      return response.forCustomer();
    }
    return isManager ? withAssignmentOptions(actor, response) : response;
  }

  @Transactional
  public ServiceRequestResponse claimRequest(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request =
        requests
            .findWithLockById(requestId)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
    if (request.getStatus() != ServiceRequest.ServiceRequestStatus.OPEN
        && request.getStatus() != ServiceRequest.ServiceRequestStatus.QUOTED) {
      throw failure(
          HttpStatus.CONFLICT,
          "REQUEST_NOT_CLAIMABLE",
          "Only open or quoted service requests can be claimed");
    }
    if (request.getAssignedManagerId() != null) {
      throw failure(
          HttpStatus.CONFLICT,
          "REQUEST_ALREADY_ASSIGNED",
          "This service request is already assigned to a Manager");
    }
    Instant assignedAt = DemoClock.now();
    try {
      request.claimByManager(manager.id(), assignedAt);
    } catch (IllegalStateException exception) {
      throw failure(HttpStatus.CONFLICT, "REQUEST_ASSIGNMENT_INVALID", exception.getMessage());
    }
    requests.saveAndFlush(request);
    recordManagerAssignmentAudit(manager.id(), request, null, manager.id(), "CLAIMED");
    return withAssignmentOptions(
        manager,
        toResponse(
            request,
            false,
            manager,
            true,
            users.findActiveUser(request.getOwnerCustomerId()).orElse(null)));
  }

  @Transactional
  public ServiceRequestResponse reassignRequest(UUID actorId, UUID requestId, UUID newManagerId) {
    UserAccess.ActiveUser admin = requireAdmin(actorId);
    ServiceRequest request = requireAdminRequestLocked(admin, requestId);
    UserAccess.ServiceManagerContact newManager =
        users
            .findActiveServiceManager(newManagerId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.BAD_REQUEST,
                        "MANAGER_NOT_ACTIVE",
                        "The selected assignee is not an active Manager"));
    UUID previousManagerId = request.getAssignedManagerId();
    Instant now = DemoClock.now();
    request.reassignManager(newManager.id(), admin.id(), now);
    requests.saveAndFlush(request);
    recordManagerAssignmentAudit(
        admin.id(),
        request,
        previousManagerId,
        newManager.id(),
        previousManagerId == null ? "ASSIGNED" : "REASSIGNED");
    if (events != null) {
      events.publishEvent(
          new ServiceRequestManagerChangedEvent(
              request.getId(),
              request.getOwnerCustomerId(),
              previousManagerId,
              newManager.id(),
              previousManagerId == null ? "ASSIGNED" : "REASSIGNED",
              request.getDescription(),
              now));
    }
    return toAdminAssignmentResponse(request);
  }

  @Transactional
  public ServiceRequestResponse unassignRequest(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser admin = requireAdmin(actorId);
    ServiceRequest request = requireAdminRequestLocked(admin, requestId);
    UUID previousManagerId = request.getAssignedManagerId();
    if (previousManagerId == null) {
      throw failure(
          HttpStatus.CONFLICT,
          "REQUEST_NOT_ASSIGNED",
          "This service request has no assigned Manager");
    }
    Instant now = DemoClock.now();
    request.unassignManager(admin.id(), now);
    requests.saveAndFlush(request);
    recordManagerAssignmentAudit(admin.id(), request, previousManagerId, null, "UNASSIGNED");
    if (events != null) {
      events.publishEvent(
          new ServiceRequestManagerChangedEvent(
              request.getId(),
              request.getOwnerCustomerId(),
              previousManagerId,
              null,
              "UNASSIGNED",
              request.getDescription(),
              now));
    }
    return toAdminAssignmentResponse(request);
  }

  @Transactional
  public ServiceRequestResponse postMessage(UUID actorId, UUID requestId, String body) {
    return postMessage(actorId, requestId, body, List.of());
  }

  @Transactional
  public ServiceRequestResponse postMessage(
      UUID actorId, UUID requestId, String body, List<MultipartFile> files) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForMessageMutation(actor, requestId);
    requireCanUseRequestMessages(actor, request);
    MediaCompressionPolicy mediaPolicy =
        mediaPolicyPort
            .map(MediaCompressionPolicyPort::getMediaCompressionPolicy)
            .orElseGet(MediaCompressionPolicy::defaults);
    List<ChatAttachmentValidator.ValidatedAttachment> uploads =
        ChatAttachmentValidator.validate(files, mediaPolicy);
    if (!StringUtils.hasText(body) && uploads.isEmpty()) {
      throw failure(
          HttpStatus.BAD_REQUEST, "MESSAGE_INVALID", "Message text or an attachment is required");
    }
    ServiceRequestMessage message;
    try {
      message = new ServiceRequestMessage(request.getId(), actor.id(), body, !uploads.isEmpty());
    } catch (IllegalArgumentException exception) {
      throw failure(HttpStatus.BAD_REQUEST, "MESSAGE_INVALID", exception.getMessage());
    }

    EvidenceObjectStore store = uploads.isEmpty() ? null : requireStore();
    List<String> storedKeys = new java.util.ArrayList<>();
    try {
      for (ChatAttachmentValidator.ValidatedAttachment upload : uploads) {
        String objectKey =
            "contracts/requests/"
                + requestId
                + "/messages/"
                + UUID.randomUUID()
                + "/"
                + upload.fileName();
        store.put(
            objectKey,
            upload.contentType(),
            upload.content().length,
            new ByteArrayInputStream(upload.content()));
        storedKeys.add(objectKey);
        message.addAttachment(
            upload.fileName(),
            upload.contentType(),
            upload.content().length,
            upload.sha256(),
            objectKey);
      }
      messages.saveAndFlush(message);
      if (!message.getAttachments().isEmpty()) {
        messageAttachments
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.BAD_GATEWAY,
                        STORAGE_UNAVAILABLE,
                        "Message attachment persistence is not configured"))
            .saveAllAndFlush(message.getAttachments());
      }
    } catch (IOException exception) {
      deleteStoredObjects(store, storedKeys);
      throw failure(HttpStatus.BAD_GATEWAY, "STORAGE_FAILED", "Failed to store message attachment");
    } catch (RuntimeException exception) {
      deleteStoredObjects(store, storedKeys);
      throw exception;
    }
    return toResponse(request);
  }

  @Transactional(readOnly = true)
  public MessageAttachmentFile openMessageAttachment(
      UUID actorId, UUID requestId, UUID messageId, UUID attachmentId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForMessageRead(actor, requestId);
    requireCanUseRequestMessages(actor, request);
    ServiceRequestMessage message =
        messages
            .findById(messageId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "Message not found"));
    ServiceRequestMessageAttachment attachment =
        messageAttachments
            .flatMap(
                repository ->
                    repository.findByIdAndMessage_IdAndMessage_RequestId(
                        attachmentId, messageId, requestId))
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "MESSAGE_ATTACHMENT_NOT_FOUND",
                        "Message attachment not found"));
    try {
      return new MessageAttachmentFile(
          attachment.getFileName(),
          attachment.getContentType(),
          attachment.getSizeBytes(),
          objectStore
              .orElseThrow(
                  () ->
                      failure(
                          HttpStatus.BAD_GATEWAY,
                          STORAGE_UNAVAILABLE,
                          "Message attachment storage is not configured"))
              .open(attachment.getObjectKey()));
    } catch (IOException exception) {
      throw failure(
          HttpStatus.BAD_GATEWAY, "STORAGE_FAILED", "Message attachment could not be opened");
    }
  }

  private ServiceRequest requireRequestForMessageRead(UserAccess.ActiveUser actor, UUID requestId) {
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.CUSTOMER) {
      return requireCustomerRequest(actor, requestId);
    }
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.MANAGER) {
      return requireRequestForManager(actor, requestId);
    }
    throw forbidden();
  }

  private ServiceRequest requireRequestForMessageMutation(
      UserAccess.ActiveUser actor, UUID requestId) {
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.CUSTOMER) {
      return requireCustomerRequestLocked(actor, requestId);
    }
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.MANAGER) {
      return requireRequestForManagerLocked(actor, requestId);
    }
    throw forbidden();
  }

  private void requireCanUseRequestMessages(UserAccess.ActiveUser actor, ServiceRequest request) {
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.MANAGER) {
      requireAssignedManager(request, actor);
    }
  }

  private static void deleteStoredObjects(EvidenceObjectStore store, List<String> keys) {
    if (store == null) return;
    for (String key : keys) {
      try {
        store.delete(key);
      } catch (IOException ignored) {
        // The metadata transaction rolls back; a cleanup failure is an orphan for storage audit.
      }
    }
  }

  public record MessageAttachmentFile(
      String fileName, String contentType, long sizeBytes, InputStream stream) {}

  @Transactional
  public ServiceRequestResponse markMessagesRead(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.MANAGER) {
      requireAssignedManager(request, actor);
    }
    List<ServiceRequestMessage> unread =
        messages.findByRequestIdAndAuthorUserIdNotAndReadAtIsNull(request.getId(), actor.id());
    if (!unread.isEmpty()) {
      Instant now = DemoClock.now();
      unread.forEach(m -> m.markRead(now));
      messages.saveAllAndFlush(unread);
    }
    return toResponse(request);
  }

  @Transactional(readOnly = true)
  public List<UserAccess.ServiceManagerContact> listActiveServiceManagers(UUID actorId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (!actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    return users.listActiveServiceManagers();
  }

  @Transactional(readOnly = true)
  public List<PartnerRegistryService.DroneFeatureOption> listPartnerCapabilities(UUID actorId) {
    requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    return partners.listActiveCapabilities();
  }

  @Transactional(readOnly = true)
  public List<PartnerCandidateResponse> evaluatePartnerCandidates(
      UUID actorId, UUID requestId, EvaluatePartnerCandidatesRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManager(manager, requestId);
    requireAssignedManager(request, manager);
    requireQuoteFirstOccurrenceWindow(request, input.plannedStartAt(), input.plannedEndAt());
    if (request.getRequestType() == RequestType.RECURRING) {
      validateRecurringQuoteSchedule(request, input.plannedStartAt(), input.plannedEndAt());
    }
    Asset asset =
        assets
            .findByIdAndOwnerCustomerId(request.getAssetId(), request.getOwnerCustomerId())
            .filter(value -> value.getStatus() != AssetStatus.RETIRED)
            .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "ASSET_NOT_FOUND", "Asset not found"));
    partners.validateRequiredDroneFeatureCodes(input.requiredDroneFeatureCodes());
    List<Instant> starts = proposedOccurrenceStarts(request, input.plannedStartAt());
    return partners
        .evaluateCandidates(
            manager.id(),
            asset,
            input.plannedStartAt(),
            input.requiredDroneFeatureCodes(),
            starts,
            (inspectorId, droneId) ->
                occurrences.hasScheduleConflict(
                    inspectorId, droneId, input.plannedStartAt(), input.plannedEndAt()),
            (inspectorId, droneId) ->
                assignment.hasPlatformScheduleConflict(
                    inspectorId, droneId, input.plannedStartAt(), input.plannedEndAt()))
        .stream()
        .map(PartnerCandidateResponse::from)
        .toList();
  }

  @Transactional(readOnly = true)
  public PartnerCandidatePageResponse evaluatePartnerCandidatesPaged(
      UUID actorId,
      UUID requestId,
      EvaluatePartnerCandidatesRequest input,
      int page,
      int pageSize,
      String search,
      String eligibility,
      String altitude,
      BigDecimal minimumCeilingMeters,
      String capabilityCode) {
    List<PartnerCandidateResponse> all = evaluatePartnerCandidates(actorId, requestId, input);
    int safePage = Math.max(page, 1);
    int safePageSize = Math.min(Math.max(pageSize, 1), 100);
    String normalizedQuery =
        search != null && !search.isBlank() ? search.trim().toLowerCase() : null;
    String eligibilityMode =
        eligibility == null || eligibility.isBlank()
            ? "ELIGIBLE_ONLY"
            : eligibility.trim().toUpperCase(java.util.Locale.ROOT);
    String altitudeMode =
        altitude == null || altitude.isBlank()
            ? "ALL"
            : altitude.trim().toUpperCase(java.util.Locale.ROOT);
    String capability =
        capabilityCode != null
                && !capabilityCode.isBlank()
                && !"ALL".equalsIgnoreCase(capabilityCode)
            ? capabilityCode.trim()
            : null;

    long eligibleCount =
        all.stream().filter(ContractWorkflowService::isSelectableCandidate).count();
    long unavailableCount = all.size() - eligibleCount;

    List<PartnerCandidateResponse> filtered =
        all.stream()
            .filter(
                candidate -> {
                  boolean selectable = isSelectableCandidate(candidate);
                  if ("UNAVAILABLE_ONLY".equals(eligibilityMode) && selectable) {
                    return false;
                  }
                  if ("ELIGIBLE_ONLY".equals(eligibilityMode) && !selectable) {
                    return false;
                  }
                  if (normalizedQuery != null) {
                    boolean matchesName =
                        candidate.inspectorName() != null
                            && candidate.inspectorName().toLowerCase().contains(normalizedQuery);
                    boolean matchesModel =
                        candidate.droneModel() != null
                            && candidate.droneModel().toLowerCase().contains(normalizedQuery);
                    boolean matchesSerial =
                        candidate.droneSerialNumber() != null
                            && candidate
                                .droneSerialNumber()
                                .toLowerCase()
                                .contains(normalizedQuery);
                    if (!matchesName && !matchesModel && !matchesSerial) {
                      return false;
                    }
                  }
                  if ("COVERS_STRUCTURE".equals(altitudeMode)) {
                    if (candidate.droneMaxAltitudeMeters() == null
                        || candidate.structureHeightMeters() == null
                        || candidate
                                .droneMaxAltitudeMeters()
                                .compareTo(candidate.structureHeightMeters())
                            < 0) {
                      return false;
                    }
                  } else if ("MINIMUM_CEILING".equals(altitudeMode)) {
                    if (minimumCeilingMeters == null
                        || candidate.droneMaxAltitudeMeters() == null
                        || candidate.droneMaxAltitudeMeters().compareTo(minimumCeilingMeters) < 0) {
                      return false;
                    }
                  }
                  if (capability != null
                      && (candidate.droneFeatureCodes() == null
                          || !candidate.droneFeatureCodes().contains(capability))) {
                    return false;
                  }
                  return true;
                })
            .toList();

    long totalCount = filtered.size();
    int totalPages = totalCount == 0 ? 0 : (int) Math.ceil((double) totalCount / safePageSize);
    int fromIndex = Math.min((safePage - 1) * safePageSize, filtered.size());
    int toIndex = Math.min(fromIndex + safePageSize, filtered.size());
    return new PartnerCandidatePageResponse(
        filtered.subList(fromIndex, toIndex),
        safePage,
        safePageSize,
        totalCount,
        totalPages,
        eligibleCount,
        unavailableCount,
        all.size());
  }

  private static boolean isSelectableCandidate(PartnerCandidateResponse candidate) {
    return candidate.eligibility() == PartnerCandidateEvaluation.Status.PASS
        && candidate.capabilityFit() == PartnerCandidateEvaluation.Status.MATCH;
  }

  @Transactional
  public ServiceRequestResponse saveQuote(
      UUID actorId, UUID requestId, IssueServiceQuoteRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    requireAssignedManager(request, manager);
    ServiceRequestQuote existing = quotes.findWithLockByRequestId(requestId).orElse(null);
    if (request.getStatus() != ServiceRequest.ServiceRequestStatus.OPEN
        && request.getStatus() != ServiceRequest.ServiceRequestStatus.QUOTED) {
      throw failure(HttpStatus.CONFLICT, "QUOTE_LOCKED", "Accepted service terms cannot be edited");
    }
    if (existing != null && request.getStatus() == ServiceRequest.ServiceRequestStatus.OPEN) {
      throw failure(
          HttpStatus.CONFLICT, "QUOTE_STATE_INVALID", "Request quote state is inconsistent");
    }
    requireQuoteFirstOccurrenceWindow(
        request, input.firstOccurrenceStartAt(), input.firstOccurrenceEndAt());
    if (request.getRequestType() == RequestType.RECURRING) {
      validateRecurringQuoteSchedule(
          request, input.firstOccurrenceStartAt(), input.firstOccurrenceEndAt());
    }
    partners.validateRequiredDroneFeatureCodes(input.requiredDroneFeatureCodes());

    // New inspection services use VND and require all 3 settlement rates to be configured.
    if ("VND".equals(input.resolvedCurrency())) {
      financeSettingsService.requireConfiguredRates();
    }
    BigDecimal previousPrice = existing == null ? null : existing.getPricePerOccurrenceVnd();
    ServiceRequest.ServiceRequestStatus previousStatus = request.getStatus();
    List<UUID> buildingIds = resolveRequestAssetIds(request);
    if (buildingIds.isEmpty() && request.getAssetId() != null) {
      buildingIds = List.of(request.getAssetId());
    }
    PerAssetQuotePricing.AllocationSummary pricingSummary = null;
    BigDecimal quoteUnitPrice = input.resolvedPrice();
    if (input.hasPerAssetLineItems()) {
      Set<UUID> allowedAssets = new HashSet<>(buildingIds);
      for (IssueServiceQuoteRequest.QuoteLineItemInput item : input.lineItems()) {
        if (item.assetId() != null && !allowedAssets.contains(item.assetId())) {
          throw failure(
              HttpStatus.BAD_REQUEST,
              "INVALID_QUOTE_ASSET",
              "Quote line item asset does not belong to this service request");
        }
      }
      pricingSummary =
          PerAssetQuotePricing.summarizeInputs(buildingIds, input.lineItems(), quoteUnitPrice);
      for (UUID buildingId : buildingIds) {
        BigDecimal buildingTotal = pricingSummary.perAssetTotals().get(buildingId);
        if (buildingTotal == null || buildingTotal.signum() <= 0) {
          throw failure(
              HttpStatus.BAD_REQUEST,
              "QUOTE_INVALID",
              "Every asset in the service request must have a positive quoted amount");
        }
      }
      quoteUnitPrice =
          pricingSummary
              .cycleTotalVnd()
              .divide(BigDecimal.valueOf(Math.max(1, buildingIds.size())), 2, RoundingMode.HALF_UP);
    }
    ServiceRequestQuote quote;
    try {
      if (existing == null) {
        quote =
            new ServiceRequestQuote(
                requestId,
                input.firstOccurrenceStartAt(),
                input.firstOccurrenceEndAt(),
                quoteUnitPrice,
                input.requiredDroneFeatureCodes(),
                manager.id());
        quotes.saveAndFlush(quote);
      } else {
        existing.revise(
            input.firstOccurrenceStartAt(),
            input.firstOccurrenceEndAt(),
            quoteUnitPrice,
            input.requiredDroneFeatureCodes(),
            manager.id());
        quote = quotes.saveAndFlush(existing);
      }
      request.markQuoted();
    } catch (IllegalArgumentException | IllegalStateException | ArithmeticException exception) {
      throw failure(HttpStatus.BAD_REQUEST, "QUOTE_INVALID", exception.getMessage());
    }
    syncQuoteLineItems(quote, input.lineItems());
    boolean multiBuildingPerAssetQuote = buildingIds.size() > 1 && input.hasPerAssetLineItems();
    if (input.inspectionItems() != null || !multiBuildingPerAssetQuote) {
      List<String> resolvedItems = input.resolvedInspectionItems();
      if (resolvedItems != null) {
        request.setInspectionItems(resolvedItems);
      }
    }
    requests.saveAndFlush(request);
    recordQuoteAudit(manager, request, quote, previousPrice, previousStatus);
    if (events != null) {
      BigDecimal eventAmount =
          pricingSummary != null && pricingSummary.perAssetPricing()
              ? pricingSummary.cycleTotalVnd()
              : quote.getEffectivePrice();
      events.publishEvent(
          new ServiceQuoteSavedEvent(
              request.getId(),
              request.getOwnerCustomerId(),
              request.getDescription(),
              existing != null,
              eventAmount,
              quote.getCurrency(),
              DemoClock.now()));
    }
    return toResponse(request);
  }

  /** Replaces the per-request inspection checkpoints managed by the assigned Service Manager. */
  @Transactional
  public ServiceRequestResponse updateInspectionItems(
      UUID actorId, UUID requestId, List<String> inspectionItems) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    requireAssignedManager(request, manager);
    boolean anyDispatched =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).stream()
            .anyMatch(occ -> occ.getInspectionId() != null);
    if (anyDispatched
        || request.getStatus() == ServiceRequest.ServiceRequestStatus.ASSIGNED
        || request.getStatus() == ServiceRequest.ServiceRequestStatus.CANCELLED) {
      throw failure(
          HttpStatus.CONFLICT,
          "CHECKPOINTS_LOCKED",
          "Inspection checkpoints cannot be modified after dispatch has started");
    }
    request.setInspectionItems(inspectionItems);
    requests.saveAndFlush(request);
    return toResponse(request);
  }

  @Transactional
  public ServiceRequestResponse acceptQuote(
      UUID actorId, UUID requestId, AcceptServiceQuoteRequest input) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.CUSTOMER);
    ServiceRequest request = requireCustomerRequestLocked(actor, requestId);
    ServiceRequestQuote quote =
        quotes
            .findWithLockByRequestId(requestId)
            .orElseThrow(
                () ->
                    failure(HttpStatus.CONFLICT, "QUOTE_NOT_FOUND", "There is no quote to accept"));
    long expectedVersion =
        input == null || input.quoteRowVersion() == null
            ? quote.getRowVersion()
            : input.quoteRowVersion();
    if (quote.getRowVersion() != expectedVersion) {
      throw failure(
          HttpStatus.CONFLICT, "QUOTE_STALE", "The quote changed. Review it before accepting.");
    }
    validatePartnerEligibilityForQuote(request, quote);
    try {
      request.acceptQuote(quote, actor.id());
      requests.saveAndFlush(request);
      recordAcceptedQuoteAudit(actor, request, quote);
      materializeOccurrences(request, quote);
      initializeRequestDepositTerms(request, quote);
    } catch (IllegalStateException exception) {
      throw failure(HttpStatus.CONFLICT, "QUOTE_ACCEPTANCE_INVALID", exception.getMessage());
    }
    requests.saveAndFlush(request);
    if (events != null) {
      events.publishEvent(
          new ServiceQuoteAcceptedEvent(
              request.getId(),
              request.getOwnerCustomerId(),
              request.getAssignedManagerId(),
              request.getDescription(),
              DemoClock.now()));
    }
    return toResponse(request);
  }

  /** Upload or replace signed contract via occurrence endpoint (attaches to parent request). */
  @Transactional
  public ServiceRequestResponse uploadOccurrenceSignedContract(
      UUID actorId, UUID requestId, UUID occurrenceId, MultipartFile file) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    occurrences
        .findWithLockById(occurrenceId)
        .filter(value -> requestId.equals(value.getRequestId()))
        .orElseThrow(
            () -> failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    return storeAndRecordSignedContract(request, file, false);
  }

  /** Scoped download of a signed contract file via occurrence endpoint. */
  @Transactional(readOnly = true)
  public DownloadedContract openOccurrenceSignedContract(
      UUID actorId, UUID requestId, UUID occurrenceId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    }
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    occurrences
        .findById(occurrenceId)
        .filter(value -> requestId.equals(value.getRequestId()))
        .orElseThrow(
            () -> failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    if (!request.hasSignedContract()) {
      throw failure(
          HttpStatus.NOT_FOUND,
          "CONTRACT_NOT_FOUND",
          "No signed contract attached to this occurrence");
    }
    EvidenceObjectStore store = requireStore();
    try {
      InputStream stream = store.open(request.getContractObjectKey());
      return new DownloadedContract(
          request.getContractFileName(),
          request.getContractContentType(),
          request.getContractSizeBytes(),
          stream);
    } catch (IOException ex) {
      throw failure(
          HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND", "Stored contract could not be opened");
    }
  }

  /** Parent request signed contract upload and pre-dispatch replacement. */
  @Transactional
  public ServiceRequestResponse uploadSignedContract(
      UUID actorId, UUID requestId, MultipartFile file) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    return storeAndRecordSignedContract(request, file, true);
  }

  private ServiceRequestResponse storeAndRecordSignedContract(
      ServiceRequest request, MultipartFile file, boolean ensureMaterialized) {
    ServiceRequest.ServiceRequestStatus status = request.getStatus();
    if (status == ServiceRequest.ServiceRequestStatus.OPEN
        || status == ServiceRequest.ServiceRequestStatus.QUOTED) {
      throw failure(
          HttpStatus.CONFLICT,
          "CONTRACT_UPLOAD_INVALID",
          "Customer must accept a quote before the signed contract is uploaded");
    }
    if (status == ServiceRequest.ServiceRequestStatus.CANCELLED) {
      throw failure(
          HttpStatus.CONFLICT,
          "CONTRACT_UPLOAD_INVALID",
          "Cancelled service requests cannot accept signed contract uploads");
    }
    if (status != ServiceRequest.ServiceRequestStatus.ACCEPTED
        && status != ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED) {
      throw failure(
          HttpStatus.CONFLICT,
          "CONTRACT_REPLACE_LOCKED",
          "Signed contract cannot be replaced after dispatch has started");
    }
    if (status == ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED) {
      boolean hasDispatchedOccurrence =
          occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId()).stream()
              .anyMatch(
                  occ ->
                      occ.getInspectionId() != null
                          || occ.getStatus() == ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);
      if (hasDispatchedOccurrence) {
        throw failure(
            HttpStatus.CONFLICT,
            "CONTRACT_REPLACE_LOCKED",
            "Signed contract cannot be replaced after dispatch has started");
      }
    }

    byte[] content = validateAndExtractFile(file);
    String contentType = file.getContentType().toLowerCase(java.util.Locale.ROOT);
    String fileName = sanitizeFileName(file.getOriginalFilename());
    String objectKey =
        "contracts/requests/" + request.getId() + "/" + UUID.randomUUID() + "/" + fileName;
    String previousObjectKey = request.getContractObjectKey();

    EvidenceObjectStore store = requireStore();
    try {
      store.put(objectKey, contentType, content.length, new ByteArrayInputStream(content));
    } catch (IOException exception) {
      throw failure(HttpStatus.BAD_GATEWAY, "STORAGE_FAILED", "Failed to store signed contract");
    }

    try {
      request.recordSignedContract(objectKey);
      ServiceRequestQuote acceptedQuote = quotes.findByRequestId(request.getId()).orElse(null);
      if (ensureMaterialized) {
        materializeOccurrences(request, acceptedQuote);
      }
      if (request.getDepositAmount() == null && acceptedQuote != null) {
        initializeRequestDepositTerms(request, acceptedQuote);
      }
      requests.saveAndFlush(request);
    } catch (RuntimeException exception) {
      try {
        store.delete(objectKey);
      } catch (IOException ignored) {
      }
      throw exception;
    }

    if (previousObjectKey != null
        && !previousObjectKey.isBlank()
        && !previousObjectKey.equals(objectKey)) {
      try {
        store.delete(previousObjectKey);
      } catch (IOException ignored) {
      }
    }

    if (events != null) {
      events.publishEvent(
          new SignedContractUploadedEvent(
              request.getId(),
              request.getOwnerCustomerId(),
              request.getDescription(),
              DemoClock.now()));
    }
    return toResponse(request);
  }

  @Transactional(readOnly = true)
  public SignedContractFile openSignedContract(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    }
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    String objectKey = request.getContractObjectKey();
    if (objectKey == null || objectKey.isBlank()) {
      throw failure(
          HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND", "Signed contract document was not found");
    }
    EvidenceObjectStore store =
        objectStore.orElseThrow(
            () ->
                failure(
                    HttpStatus.BAD_GATEWAY,
                    STORAGE_UNAVAILABLE,
                    "Contract storage is not configured"));
    try {
      InputStream stream = store.open(objectKey);
      return new SignedContractFile(
          request.getContractFileName(),
          request.getContractContentType(),
          request.getContractSizeBytes(),
          stream);
    } catch (IOException exception) {
      throw failure(HttpStatus.BAD_GATEWAY, STORAGE_UNAVAILABLE, "Contract storage is unavailable");
    }
  }

  @Transactional
  public ServiceRequestResponse assignOccurrence(
      UUID actorId, UUID requestId, UUID occurrenceId, AssignOccurrenceRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    if (request.getStatus() != ServiceRequest.ServiceRequestStatus.ACCEPTED
        && request.getStatus() != ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED
        && request.getStatus() != ServiceRequest.ServiceRequestStatus.ASSIGNED) {
      throw failure(
          HttpStatus.CONFLICT,
          "ASSIGNMENT_INVALID",
          "A signed contract is required before assignment");
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));

    if (!request.hasSignedContract()) {
      throw failure(
          HttpStatus.CONFLICT,
          "OCCURRENCE_CONTRACT_REQUIRED",
          "Service request must have a signed contract attached before assignment");
    }
    if (!request.isDepositPaid() && !occurrence.isDepositPaid()) {
      throw failure(
          HttpStatus.CONFLICT,
          "DEPOSIT_REQUIRED",
          "Contract deposit must be confirmed before assigning an Inspector");
    }

    Map<String, Object> acceptedSnapshot = request.getAcceptedTermsSnapshot();
    if (acceptedSnapshot == null) {
      throw failure(
          HttpStatus.CONFLICT,
          "ACCEPTED_TERMS_MISSING",
          "The accepted quote snapshot is required before dispatch");
    }
    ServiceRequestQuote acceptedQuote =
        quotes
            .findByRequestId(requestId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.CONFLICT,
                        "QUOTE_NOT_FOUND",
                        "The accepted quote is required before dispatch"));
    requireQuotedOccurrenceWindow(
        request,
        acceptedQuote.getFirstOccurrenceStartAt(),
        acceptedQuote.getFirstOccurrenceEndAt(),
        input.plannedStartAt(),
        input.plannedEndAt());
    List<String> acceptedFeatures = stringList(acceptedSnapshot.get("requiredDroneFeatureCodes"));
    partners.validateRequiredDroneFeatureCodes(acceptedFeatures);
    UUID dispatchAssetId =
        occurrence.getAssetId() != null ? occurrence.getAssetId() : request.getAssetId();
    Asset dispatchAsset =
        assets
            .findByIdAndOwnerCustomerId(dispatchAssetId, request.getOwnerCustomerId())
            .filter(value -> value.getStatus() != AssetStatus.RETIRED)
            .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "ASSET_NOT_FOUND", "Asset not found"));
    if (input.inspectorId() == null || input.droneId() == null) {
      throw failure(
          HttpStatus.BAD_REQUEST, "PARTNER_PAIR_INVALID", "Inspector and drone are required");
    }
    boolean contractConflict =
        occurrences.hasScheduleConflict(
            input.inspectorId(), input.droneId(), input.plannedStartAt(), input.plannedEndAt());
    boolean inspectionConflict =
        assignment.hasPlatformScheduleConflict(
            input.inspectorId(), input.droneId(), input.plannedStartAt(), input.plannedEndAt());
    var candidate =
        partners.evaluateCandidate(
            manager.id(),
            input.inspectorId(),
            input.droneId(),
            input.plannedStartAt(),
            input.plannedEndAt(),
            dispatchAsset,
            acceptedFeatures,
            contractConflict,
            inspectionConflict);
    requireCandidateEligible(candidate, HttpStatus.CONFLICT);
    if (contractConflict) {
      throw failure(
          HttpStatus.CONFLICT,
          "SCHEDULE_CONFLICT",
          "Selected Inspector or drone has another assigned contract occurrence during this window");
    }
    partners.lockEligibleInspector(input.inspectorId(), input.plannedStartAt());
    Drone lockedDrone =
        partners.lockEligibleDrone(input.droneId(), input.inspectorId(), input.plannedStartAt());
    var lockedCandidate =
        PartnerCandidateEvaluation.evaluate(
            input.inspectorId(),
            lockedDrone.getId(),
            candidate.inspectorName(),
            candidate.inspectorAvatarUrl(),
            lockedDrone.getSerialNumber(),
            lockedDrone.getModel(),
            !lockedDrone.getImageFileKeys().isEmpty(),
            users.findActiveUser(input.inspectorId()).orElse(null),
            lockedDrone,
            input.plannedStartAt(),
            occurrences.hasScheduleConflict(
                input.inspectorId(), input.droneId(), input.plannedStartAt(), input.plannedEndAt()),
            assignment.hasPlatformScheduleConflict(
                input.inspectorId(), input.droneId(), input.plannedStartAt(), input.plannedEndAt()),
            true,
            dispatchAsset,
            acceptedFeatures);
    requireCandidateEligible(lockedCandidate, HttpStatus.CONFLICT);
    List<String> requestItems = resolveOccurrenceInspectionItems(request, dispatchAssetId);
    List<InspectionItemRequirement> requirements =
        resolveItemRequirements(acceptedQuote, dispatchAssetId, requestItems);
    UUID inspectionId;
    if (requirements.stream().anyMatch(item -> item.minPhotos() > 0 || item.minVideos() > 0)) {
      inspectionId =
          assignment.assign(
              request.getOwnerCustomerId(),
              dispatchAssetId,
              input.inspectorId(),
              input.droneId(),
              input.plannedStartAt(),
              input.plannedEndAt(),
              manager.id(),
              request.getSourceInspectionId(),
              requestItems,
              requirements);
    } else if (!requestItems.isEmpty()) {
      inspectionId =
          assignment.assign(
              request.getOwnerCustomerId(),
              dispatchAssetId,
              input.inspectorId(),
              input.droneId(),
              input.plannedStartAt(),
              input.plannedEndAt(),
              manager.id(),
              request.getSourceInspectionId(),
              requestItems);
    } else if (request.getSourceInspectionId() != null) {
      inspectionId =
          assignment.assign(
              request.getOwnerCustomerId(),
              dispatchAssetId,
              input.inspectorId(),
              input.droneId(),
              input.plannedStartAt(),
              input.plannedEndAt(),
              manager.id(),
              request.getSourceInspectionId());
    } else {
      inspectionId =
          assignment.assign(
              request.getOwnerCustomerId(),
              dispatchAssetId,
              input.inspectorId(),
              input.droneId(),
              input.plannedStartAt(),
              input.plannedEndAt(),
              manager.id());
    }
    occurrence.assign(
        input.inspectorId(),
        input.droneId(),
        inspectionId,
        input.plannedStartAt(),
        input.plannedEndAt(),
        manager.id());
    if (occurrence.getTotalPrice() == null && request.getAcceptedQuoteId() != null) {
      quotes
          .findByRequestId(request.getId())
          .ifPresent(
              savedQuote -> {
                BigDecimal fallbackPrice =
                    resolveOccurrencePrice(request, savedQuote, dispatchAssetId);
                if (fallbackPrice == null) {
                  return;
                }
                Optional<InspectionFinanceSettings> currentSettings =
                    financeSettingsService != null
                        ? financeSettingsService.findCurrentSettings()
                        : Optional.empty();
                if (currentSettings.isPresent() && currentSettings.get().isFullyConfigured()) {
                  InspectionFinanceSettings s = currentSettings.get();
                  occurrence.snapshotFinance(fallbackPrice, s.getCommissionRate());
                } else {
                  occurrence.snapshotFinance(fallbackPrice, null);
                }
              });
    }
    occurrences.saveAndFlush(occurrence);
    boolean anyPending =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId).stream()
            .anyMatch(
                value ->
                    value.getStatus()
                        == ServiceRequestOccurrence.OccurrenceStatus.PENDING_ASSIGNMENT);
    if (!anyPending) {
      request.markAssigned();
      requests.saveAndFlush(request);
    }
    return toResponse(request);
  }

  @Transactional
  public ServiceRequestResponse unassignOccurrence(
      UUID actorId, UUID requestId, UUID occurrenceId) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    if (request.getStatus() != ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED
        && request.getStatus() != ServiceRequest.ServiceRequestStatus.ASSIGNED) {
      throw failure(
          HttpStatus.CONFLICT,
          "INVALID_STATE",
          "Only contracted occurrences may have their assignment cancelled.");
    }
    ServiceRequestOccurrence occurrence = requireOccurrenceLocked(requestId, occurrenceId);
    if (occurrence.getStatus() != ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED) {
      throw failure(
          HttpStatus.CONFLICT,
          "INVALID_STATE",
          "Only an assigned occurrence may have its assignment cancelled.");
    }
    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID
        || occurrence.getPayoutStatus() != ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING
        || occurrence.getReportAcceptedAt() != null) {
      throw failure(
          HttpStatus.CONFLICT,
          "OCCURRENCE_ALREADY_SETTLED",
          "Cannot cancel assignment for an occurrence whose report was accepted or payment was settled");
    }
    if (occurrence.getInspectionId() != null) {
      assignment.revokeUnacceptedAssignment(manager.id(), occurrence.getInspectionId(), null);
    }
    try {
      occurrence.revokeAssignment();
    } catch (IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "OCCURRENCE_ALREADY_SETTLED", ex.getMessage());
    }
    occurrences.saveAndFlush(occurrence);
    request.reopenForAssignment();
    requests.saveAndFlush(request);
    return toResponse(request);
  }

  /** Customer reviews and explicitly accepts the published report version. */
  @Transactional
  public ServiceRequestResponse customerAcceptReport(
      UUID actorId, UUID requestId, UUID occurrenceId, UUID versionId) {
    UserAccess.ActiveUser customer = requireActor(actorId, Mf2ActorPolicy.ActorKind.CUSTOMER);
    ServiceRequest request = requireCustomerRequestLocked(customer, requestId);
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    if (occurrence.getInspectionId() == null) {
      throw failure(
          HttpStatus.CONFLICT,
          "INSPECTION_NOT_ASSIGNED",
          "Occurrence has not been assigned an inspection");
    }
    if (versionId == null) {
      throw failure(
          HttpStatus.BAD_REQUEST, "REPORT_VERSION_REQUIRED", "Report version ID is required");
    }

    if (reportAccess.isPresent()
        && !reportAccess.get().isReportPublished(occurrence.getInspectionId(), versionId)) {
      throw failure(
          HttpStatus.CONFLICT,
          "REPORT_NOT_PUBLISHED",
          "Only a published report version can be accepted by the customer");
    }

    if (occurrence.getReportAcceptedAt() != null) {
      throw failure(
          HttpStatus.CONFLICT,
          "REPORT_ALREADY_ACCEPTED",
          "This inspection report has already been accepted");
    }

    try {
      occurrence.acceptReport(versionId, customer.id());
      int dueDays =
          Optional.ofNullable(financeSettingsService)
              .flatMap(InspectionFinanceSettingsService::findCurrentSettings)
              .map(InspectionFinanceSettings::getPaymentDueDays)
              .orElseGet(paymentDueProperties::defaultPaymentDueDays);
      occurrence.startPaymentDueWindow(Duration.ofDays(dueDays));
    } catch (IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "REPORT_ACCEPTANCE_INVALID", ex.getMessage());
    }
    occurrences.saveAndFlush(occurrence);
    if (events != null) {
      events.publishEvent(
          new CustomerReportAcceptedEvent(
              request.getId(),
              occurrence.getId(),
              occurrence.getInspectionId(),
              request.getOwnerCustomerId(),
              request.getAssignedManagerId(),
              occurrence.getPaymentDueAt(),
              DemoClock.now()));
    }
    return toResponse(request).forCustomer();
  }

  /** Manager manually confirms exact matching bank transfer receipt from Customer. */
  @Transactional
  public ServiceRequestResponse confirmOccurrencePayment(
      UUID actorId, UUID requestId, UUID occurrenceId, ConfirmOccurrencePaymentRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    if (occurrence.getReportAcceptedAt() == null) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYMENT_NOT_DUE",
          "Customer must accept the published report before payment can be confirmed");
    }
    boolean alreadyPaid = occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID;
    if (!alreadyPaid && occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE) {
      throw failure(
          HttpStatus.CONFLICT, "PAYMENT_NOT_DUE", "Payment must be due before confirmation");
    }
    if (occurrence.hasActivePaymentOrder("SEPAY") || occurrence.hasActivePaymentOrder("VNPAY")) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYMENT_ORDER_ALREADY_OPEN",
          "Reset the active online payment order before confirming a manual transfer");
    }
    java.math.BigDecimal expectedDue = occurrence.getRemainingBalanceDue();
    if (expectedDue != null && input.amount().compareTo(expectedDue) != 0) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYMENT_AMOUNT_MISMATCH",
          "Payment amount must exactly match remaining balance due: " + expectedDue);
    }
    try {
      if (!alreadyPaid) checkManualReference(input.paymentReference());
      occurrence.confirmPayment(input.paymentReference(), input.amount(), manager.id());
      markPayoutEligibleAfterCustomerPayment(occurrence);
    } catch (IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "PAYMENT_CONFIRMATION_INVALID", ex.getMessage());
    }
    occurrences.saveAndFlush(occurrence);
    if (!alreadyPaid) {
      publishPaymentSettled(occurrence);
    }
    return toResponse(request);
  }

  @Transactional
  public ServiceRequestResponse cancelRequest(UUID actorId, UUID requestId, String reason) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    String cleanReason = reason != null && !reason.isBlank() ? reason.trim() : null;
    if (request.getStatus() == ServiceRequest.ServiceRequestStatus.CANCELLED) {
      return toResponse(request);
    }
    if (request.getStatus() != ServiceRequest.ServiceRequestStatus.OPEN
        && request.getStatus() != ServiceRequest.ServiceRequestStatus.QUOTED) {
      throw failure(
          HttpStatus.CONFLICT, "INVALID_STATE", "Only open or quoted requests may be cancelled.");
    }
    request.cancelOpenOrQuoted();
    requests.saveAndFlush(request);
    String notice =
        cleanReason != null
            ? "Request cancelled by Manager: " + cleanReason
            : "Request cancelled by Manager.";
    messages.saveAndFlush(new ServiceRequestMessage(requestId, manager.id(), notice, false));
    if (events != null) {
      events.publishEvent(
          new ServiceRequestCancelledEvent(
              request.getId(),
              request.getOwnerCustomerId(),
              request.getDescription(),
              cleanReason,
              DemoClock.now()));
    }
    return toResponse(request);
  }

  @Transactional
  public ServiceRequestResponse cancelOccurrence(
      UUID actorId, UUID requestId, UUID occurrenceId, String reason) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    if (request.getStatus() != ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED
        && request.getStatus() != ServiceRequest.ServiceRequestStatus.ASSIGNED) {
      throw failure(
          HttpStatus.CONFLICT, "INVALID_STATE", "Only contracted occurrences may be cancelled.");
    }
    ServiceRequestOccurrence occurrence = requireOccurrenceLocked(requestId, occurrenceId);
    if (occurrence.getStatus() == ServiceRequestOccurrence.OccurrenceStatus.CANCELLED) {
      return toResponse(request);
    }
    String cleanReason = reason != null && !reason.isBlank() ? reason.trim() : null;
    cancelSingleOccurrence(manager.id(), occurrence, cleanReason);
    List<ServiceRequestOccurrence> allOccurrences =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId);
    if (request.syncStatusAfterOccurrenceCancellation(allOccurrences)) {
      requests.saveAndFlush(request);
    }
    if (cleanReason != null) {
      messages.saveAndFlush(
          new ServiceRequestMessage(
              requestId,
              manager.id(),
              "Scheduled flight #" + occurrence.getOccurrenceIndex() + " cancelled: " + cleanReason,
              false));
    }
    return toResponse(request);
  }

  private void cancelSingleOccurrence(
      UUID actorId, ServiceRequestOccurrence occurrence, String cleanReason) {
    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID
        || occurrence.getReportAcceptedAt() != null) {
      throw failure(
          HttpStatus.CONFLICT,
          "OCCURRENCE_ALREADY_SETTLED",
          "Cannot cancel an occurrence whose report was accepted or payment was settled");
    }
    if (occurrence.getInspectionId() != null) {
      assignment.cancelInspection(actorId, occurrence.getInspectionId(), cleanReason);
    }
    try {
      occurrence.syncCancelFromInspection();
    } catch (IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "OCCURRENCE_ALREADY_SETTLED", ex.getMessage());
    }
    occurrences.saveAndFlush(occurrence);
  }

  private void syncRequestCancellationWhenAllOccurrencesCancelled(ServiceRequest request) {
    if (request == null || request.getId() == null) {
      return;
    }
    List<ServiceRequestOccurrence> siblings =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId());
    if (siblings != null
        && !siblings.isEmpty()
        && siblings.stream()
            .allMatch(
                item -> item.getStatus() == ServiceRequestOccurrence.OccurrenceStatus.CANCELLED)) {
      if (request.getStatus() == ServiceRequest.ServiceRequestStatus.ASSIGNED
          || request.getStatus() == ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED) {
        request.cancelWhenAllOccurrencesCancelled();
        requests.saveAndFlush(request);
      }
    }
  }

  private void publishPaymentSettled(ServiceRequestOccurrence occurrence) {
    if (occurrence == null || occurrence.getId() == null) {
      return;
    }
    recordFinanceAudit(
        occurrence.getPaymentConfirmedByUserId(),
        "SERVICE_OCCURRENCE",
        occurrence.getId(),
        "PAYMENT_SETTLED",
        "PAID",
        "method="
            + occurrence.getPaymentMethod()
            + ",amount="
            + occurrence.getRemainingBalanceDue());
    if (events == null) {
      return;
    }
    events.publishEvent(
        new PaymentSettledEvent(
            occurrence.getId(),
            occurrence.getRequestId(),
            occurrence.getInspectionId(),
            occurrence.getInspectorId(),
            occurrence.getPaymentReference(),
            occurrence.getRemainingBalanceDue(),
            occurrence.getPaymentMethod(),
            occurrence.getPaymentConfirmedAt() != null
                ? occurrence.getPaymentConfirmedAt()
                : DemoClock.now(),
            occurrence.getPayoutAdvanceRecoveredAmount()));
  }

  public record RefundReview(
      int days,
      Instant deadline,
      boolean eligible,
      BigDecimal amount,
      Boolean inspectorPaid,
      List<RefundDecision> history) {}

  public record RefundDecision(
      UUID id,
      String status,
      String reason,
      Instant requestedAt,
      String rejection,
      String transferReference,
      BigDecimal amount,
      String requestReference) {}

  private int refundDays() {
    return jdbcTemplate.queryForObject(
        """
        SELECT refund_days FROM payment_policies WHERE singleton
        """,
        Integer.class);
  }

  @Transactional
  public int refundWindow(UUID actorId, Integer days) {
    if (users.findActiveUser(actorId).filter(user -> user.hasRole(Roles.ADMIN)).isEmpty())
      throw forbidden();
    if (days == null) return refundDays();
    if (days < 1 || days > 365)
      throw failure(HttpStatus.BAD_REQUEST, "INVALID_REFUND_WINDOW", "Choose 1 to 365 days");
    jdbcTemplate.update("UPDATE payment_policies SET refund_days=? WHERE singleton", days);
    jdbcTemplate.update(
        """
        INSERT INTO audit_events(actor_user_id,action,aggregate_type,aggregate_id,after_status,safe_metadata)
        VALUES (?,'MF4_REFUND_WINDOW','REFUND_POLICY',?,'UPDATED',jsonb_build_object('days',?::int))
        """,
        actorId,
        new UUID(0, 0),
        days);
    return days;
  }

  private static boolean customerRefund(ServiceRefund r, ServiceRequest request) {
    return request.getOwnerCustomerId().equals(r.getInitiatedByUserId());
  }

  @Transactional(readOnly = true)
  public RefundReview refundReview(UUID actorId, UUID requestId, UUID occurrenceId) {
    var actor = requireActor(actorId, null);
    var request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.MANAGER)) requireAssignedManager(request, actor);
    if (!actor.hasRole(Roles.ADMIN)
        && !actor.hasRole(Roles.MANAGER)
        && !(actor.hasRole(Roles.CUSTOMER) && actorId.equals(request.getOwnerCustomerId()))) {
      throw failure(HttpStatus.NOT_FOUND, "FINANCE_NOT_FOUND", "Financial record not found");
    }
    var o =
        occurrences
            .findById(occurrenceId)
            .filter(row -> requestId.equals(row.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    int days = refundDays();
    var paid = o.getPaymentConfirmedAt();
    return new RefundReview(
        days,
        paid == null ? null : paid.plus(Duration.ofDays(days)),
        o.canRequestFullRefund(DemoClock.now(), days),
        o.getTotalPrice(),
        actor.hasRole(Roles.MANAGER)
            ? o.getPayoutStatus() == ServiceRequestOccurrence.OccurrencePayoutStatus.PAID
            : null,
        o.getRefunds().stream()
            .filter(r -> customerRefund(r, request))
            .map(
                r ->
                    new RefundDecision(
                        r.getId(),
                        switch (r.getStatus()) {
                          case INITIATED -> r.getApprovedAt() != null ? "APPROVED" : "REQUESTED";
                          case COMPLETED -> "REFUNDED";
                          case CANCELLED -> "REJECTED";
                        },
                        r.getReason(),
                        r.getInitiatedAt(),
                        r.getCancellationReason(),
                        r.getReference(),
                        r.getAmount(),
                        r.getRequestReference()))
            .toList());
  }

  @Transactional
  public UUID approveRefund(UUID actorId, UUID requestId, UUID occurrenceId, UUID refundId) {
    var manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    var request = requireRequestForManagerLocked(manager, requestId);
    var o = requireOccurrenceLocked(requestId, occurrenceId);
    var refund =
        o.getRefunds().stream()
            .filter(
                r ->
                    refundId.equals(r.getId())
                        && customerRefund(r, request)
                        && r.getStatus() == ServiceRefund.RefundStatus.INITIATED)
            .findFirst()
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.CONFLICT, "REFUND_NOT_PENDING", "No pending customer request"));
    if (refund.getApprovedAt() != null)
      throw failure(HttpStatus.CONFLICT, "REFUND_APPROVED", "Already approved");
    refund.approve(actorId);
    occurrences.saveAndFlush(o);
    jdbcTemplate.update(
        """
        INSERT INTO audit_events(actor_user_id,action,aggregate_type,aggregate_id,after_status)
        VALUES (?,'MF4_REFUND_APPROVED','SERVICE_REFUND',?,'APPROVED')
        """,
        actorId,
        refundId);
    events.publishEvent(
        new OccurrenceRefundEvent(
            refundId,
            occurrenceId,
            requestId,
            o.getInspectionId(),
            request.getOwnerCustomerId(),
            null,
            actorId,
            "APPROVED",
            refund.getAmount(),
            refund.getRequestReference(),
            null,
            DemoClock.now()));
    return refundId;
  }

  @Transactional
  public UUID requestFullRefund(
      UUID actorId, UUID requestId, UUID occurrenceId, String reason, List<MultipartFile> files) {
    var customer = requireActor(actorId, Mf2ActorPolicy.ActorKind.CUSTOMER);
    var request = requireCustomerRequestLocked(customer, requestId);
    var occurrence = requireOccurrenceLocked(requestId, occurrenceId);
    if (reason == null || reason.isBlank() || reason.length() > 2000)
      throw failure(
          HttpStatus.BAD_REQUEST,
          "REFUND_REASON_REQUIRED",
          "Provide a refund reason (1-2000 characters)");
    ServiceRefund refund;
    try {
      refund = occurrence.requestFullRefund(reason.strip(), actorId, refundDays());
      occurrences.flush();
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "REFUND_INITIATION_INVALID", ex.getMessage());
    }
    if (files != null && !files.isEmpty())
      postMessage(actorId, requestId, "Refund evidence - " + refund.getRequestReference(), files);
    if (events != null) {
      events.publishEvent(
          new OccurrenceRefundEvent(
              refund.getId(),
              occurrence.getId(),
              request.getId(),
              occurrence.getInspectionId(),
              request.getOwnerCustomerId(),
              occurrence.getPayoutStatus() == ServiceRequestOccurrence.OccurrencePayoutStatus.PAID
                  ? null
                  : occurrence.getInspectorId(),
              request.getAssignedManagerId(),
              "INITIATED",
              refund.getAmount(),
              refund.getRequestReference(),
              refund.getReason(),
              DemoClock.now()));
    }
    recordFinanceAudit(
        actorId,
        "SERVICE_OCCURRENCE",
        occurrence.getId(),
        "REFUND_INITIATED",
        "PENDING",
        "amount=" + refund.getAmount() + ",ref=" + refund.getRequestReference());
    return refund.getId();
  }

  private void storeProof(
      UUID occurrenceId,
      UUID managerId,
      String kind,
      String ref,
      com.smartdroneinspection.contracts.api.dto.request.TransferProofRequest proof,
      UserAccess.PayoutBankDetails bank) {
    String bankName = bank == null ? proof.bank() : bank.bankName();
    String number = bank == null ? proof.accountNumber() : bank.accountNumber();
    String holder = bank == null ? proof.holder() : bank.accountHolder();
    if (!StringUtils.hasText(bankName)
        || !StringUtils.hasText(number)
        || !StringUtils.hasText(holder)
        || proof.transferredAt().isAfter(DemoClock.now().plusSeconds(60)))
      throw failure(
          HttpStatus.BAD_REQUEST, "TRANSFER_PROOF_INVALID", "Check transfer date and beneficiary");
    String media = ChatAttachmentValidator.resolveContentType(proof.content(), proof.mediaType());
    if (!media.startsWith("image/") && !"application/pdf".equals(media))
      throw failure(HttpStatus.BAD_REQUEST, "TRANSFER_PROOF_INVALID", "Upload an image or PDF");
    jdbcTemplate.update(
        """
       INSERT INTO finance_transfer_proofs(occurrence_id,kind,reference,bank,account_number,holder,
           transferred_at,recorded_at,actor,media_type,content,checksum)
       VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
       """,
        occurrenceId,
        kind,
        ref.strip(),
        bankName.strip(),
        number.strip(),
        holder.strip(),
        java.sql.Timestamp.from(proof.transferredAt()),
        java.sql.Timestamp.from(DemoClock.now()),
        managerId,
        media,
        proof.content(),
        ChatAttachmentValidator.sha256(proof.content()));
  }

  private void checkManualReference(String reference) {
    if (jdbcTemplate != null
        && Boolean.TRUE.equals(
            jdbcTemplate.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM finance_references WHERE provider='MANUAL_WIRE' AND reference=lower(btrim(?)))",
                Boolean.class,
                reference)))
      throw failure(
          HttpStatus.CONFLICT,
          "DUPLICATE_TRANSFER_REFERENCE",
          "This transfer reference was already used");
  }

  @Transactional
  public ServiceRequestResponse completeOccurrenceRefund(
      UUID actorId,
      UUID requestId,
      UUID occurrenceId,
      UUID refundId,
      CompleteOccurrenceRefundRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    ServiceRequestOccurrence occurrence = requireOccurrenceLocked(requestId, occurrenceId);
    var proof = input.proof();
    for (var r : occurrence.getRefunds()) {
      if (!refundId.equals(r.getId()) || !customerRefund(r, request)) continue;
      if (r.getApprovedAt() == null)
        throw failure(HttpStatus.CONFLICT, "REFUND_NOT_APPROVED", "Approve the refund first");
      if (occurrence.getCommissionAmount() == null)
        throw failure(HttpStatus.CONFLICT, "REFUND_ALLOCATION_INVALID", "Check commission");
      input =
          new CompleteOccurrenceRefundRequest(
              BigDecimal.ZERO,
              occurrence.getCommissionAmount(),
              r.getAmount().subtract(occurrence.getCommissionAmount()),
              input.externalReference());
    }
    if (refundRepository.isPresent()
        && refundRepository.get().existsByReferenceIgnoreCase(input.externalReference().trim())) {
      throw failure(
          HttpStatus.CONFLICT,
          "REFUND_REFERENCE_DUPLICATE",
          "Refund transfer reference has already been recorded");
    }
    try {
      checkManualReference(input.externalReference());
      if (proof != null)
        storeProof(occurrenceId, actorId, "REFUND", input.externalReference(), proof, null);
      occurrence.completeRefund(
          refundId,
          input.inspectorPayoutReduction(),
          input.platformCommissionAdjustment(),
          input.platformAbsorbedAmount(),
          input.externalReference(),
          manager.id(),
          requireReceivables());
      occurrences.saveAndFlush(occurrence);
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "REFUND_COMPLETION_INVALID", ex.getMessage());
    }
    if (events != null) {
      events.publishEvent(
          new OccurrenceRefundEvent(
              refundId,
              occurrence.getId(),
              request.getId(),
              occurrence.getInspectionId(),
              request.getOwnerCustomerId(),
              occurrence.getInspectorId(),
              request.getAssignedManagerId(),
              "COMPLETED",
              null,
              input.externalReference(),
              null,
              DemoClock.now()));
    }
    recordFinanceAudit(
        manager.id(),
        "SERVICE_OCCURRENCE",
        occurrence.getId(),
        "REFUND_COMPLETED",
        "REFUNDED",
        "ref=" + input.externalReference());
    return toResponse(request);
  }

  @Transactional
  public ServiceRequestResponse cancelOccurrenceRefund(
      UUID actorId,
      UUID requestId,
      UUID occurrenceId,
      UUID refundId,
      CancelOccurrenceRefundRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    ServiceRequestOccurrence occurrence = requireOccurrenceLocked(requestId, occurrenceId);
    try {
      if (occurrence.getRefunds().stream()
          .anyMatch(r -> refundId.equals(r.getId()) && r.getApprovedAt() != null))
        throw new IllegalStateException("An approved refund cannot be rejected");
      occurrence.cancelRefund(refundId, input.reason(), manager.id());
      occurrences.saveAndFlush(occurrence);
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "REFUND_CANCELLATION_INVALID", ex.getMessage());
    }
    if (events != null) {
      events.publishEvent(
          new OccurrenceRefundEvent(
              refundId,
              occurrence.getId(),
              request.getId(),
              occurrence.getInspectionId(),
              request.getOwnerCustomerId(),
              occurrence.getInspectorId(),
              request.getAssignedManagerId(),
              "CANCELLED",
              null,
              null,
              input.reason(),
              DemoClock.now()));
    }
    return toResponse(request);
  }

  @Transactional
  public ServiceRequestResponse reconcileRefundAllocation(
      UUID actorId,
      UUID requestId,
      UUID occurrenceId,
      UUID refundId,
      ReconcileRefundAllocationRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    ServiceRequestOccurrence occurrence = requireOccurrenceLocked(requestId, occurrenceId);
    try {
      occurrence.reconcileRefundAllocation(
          refundId,
          input.inspectorReceivableAmount(),
          input.platformAbsorbedPlanAmount(),
          input.inspectorPayoutReduction(),
          input.platformCommissionAdjustment(),
          input.platformAbsorbedAmount(),
          manager.id(),
          input.reconciliationReference(),
          input.note(),
          requireReceivables());
      occurrences.saveAndFlush(occurrence);
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "REFUND_ALLOCATION_INVALID", ex.getMessage());
    }
    return toResponse(request);
  }

  @Transactional
  public ServiceRequestResponse recordInspectorReceivableRecovery(
      UUID actorId,
      UUID requestId,
      UUID occurrenceId,
      UUID receivableId,
      RecordInspectorReceivableRecoveryRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    ServiceRequestOccurrence occurrence = requireOccurrenceLocked(requestId, occurrenceId);
    try {
      occurrence.recordReceivableRecovery(
          receivableId,
          input.amount(),
          input.externalReference(),
          input.note(),
          manager.id(),
          requireReceivables());
      occurrences.saveAndFlush(occurrence);
    } catch (IllegalArgumentException | IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "RECEIVABLE_RECOVERY_INVALID", ex.getMessage());
    }
    if (events != null && occurrence.getInspectorId() != null) {
      events.publishEvent(
          new InspectorReceivableRecoveryEvent(
              receivableId,
              occurrence.getId(),
              request.getId(),
              occurrence.getInspectorId(),
              input.amount(),
              input.externalReference(),
              DemoClock.now()));
    }
    return toResponse(request);
  }

  private ServiceRequestOccurrence requireOccurrenceLocked(UUID requestId, UUID occurrenceId) {
    return occurrences
        .findWithLockById(occurrenceId)
        .filter(value -> requestId.equals(value.getRequestId()))
        .orElseThrow(
            () -> failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
  }

  private InspectorReceivableRepository requireReceivables() {
    return receivables.orElseThrow(
        () ->
            failure(
                HttpStatus.SERVICE_UNAVAILABLE,
                "RECEIVABLES_UNAVAILABLE",
                "Inspector receivables are not configured"));
  }

  /**
   * Owning Customer or assigned Manager clears a resolvable unpaid gateway order before
   * switching/retrying.
   */
  @Transactional
  public ServiceRequestResponse cancelUnpaidPaymentOrder(
      UUID actorId, UUID requestId, UUID occurrenceId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    ServiceRequest request;
    if (actor.hasRole(Roles.MANAGER)) {
      request = requireRequestForManagerLocked(actor, requestId);
    } else if (actor.hasRole(Roles.CUSTOMER)) {
      request = requireCustomerRequestLocked(actor, requestId);
    } else {
      throw forbidden();
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    Long orderCode = occurrence.getGatewayOrderCode();
    String method = occurrence.getPaymentMethod();
    if (orderCode == null || orderCode <= 0 || method == null || method.isBlank()) {
      throw failure(
          HttpStatus.CONFLICT, "PAYMENT_ORDER_NOT_FOUND", "No active payment order is recorded");
    }
    if (occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYMENT_ORDER_NOT_CANCELLABLE",
          "Only an unpaid due order can be cancelled");
    }
    if ("SEPAY".equalsIgnoreCase(method) || "VNPAY".equalsIgnoreCase(method)) {
      // Clear any pending online gateway order immediately so customers can retry or switch
      // payment methods smoothly. Late notifications for superseded order codes are audited in
      // gateway_inbound_transactions.
    } else if (!"MANUAL_WIRE".equalsIgnoreCase(method)) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYMENT_METHOD_UNSUPPORTED",
          "The saved payment method cannot be cancelled through this workflow");
    }
    occurrence.clearUnpaidPaymentOrder(orderCode, method);
    occurrences.saveAndFlush(occurrence);
    return toResponse(request);
  }

  /**
   * Record an already completed platform-funded transfer, without settling the Customer invoice.
   */
  @Transactional
  public OccurrenceFinanceResponse recordOccurrencePayoutAdvance(
      UUID actorId, UUID requestId, UUID occurrenceId, RecordInspectorPayoutAdvanceRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    requireAssignedManager(request, manager);
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    if (occurrence.getPayout() == null || occurrence.getInspectorId() == null) {
      throw failure(
          HttpStatus.CONFLICT,
          "INSPECTOR_ADVANCE_UNAVAILABLE",
          "Inspector payout is not available");
    }
    UserAccess.PayoutBankDetails bank =
        users.findInspectorPayoutBankDetails(occurrence.getInspectorId()).orElse(null);
    if (bank == null || !bank.isComplete()) {
      throw failure(
          HttpStatus.CONFLICT,
          "INSPECTOR_PAYOUT_BANK_INFO_REQUIRED",
          "Inspector must enter payout bank account details");
    }
    String reference = input.payoutReference().trim();
    if (occurrences.existsPayoutAdvanceReference(reference)
        || occurrences.existsOtherByPayoutReferenceIgnoreCase(occurrenceId, reference)) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYOUT_REFERENCE_DUPLICATE",
          "External payout reference is already used");
    }
    try {
      if (occurrence.isOverduePayoutAdvanceEligible(DemoClock.now())
          && !paymentPolicy.get().allowsAdvance(occurrence, DemoClock.now()))
        throw new IllegalStateException(
            "Advance is not available under the current payment policy");
      checkManualReference(reference);
      if (input.proof() != null)
        storeProof(occurrenceId, actorId, "PAYOUT", reference, input.proof(), bank);
      occurrence
          .getPayout()
          .snapshotRecipient(
              bank.bankName(), bank.accountNumber(), bank.accountHolder(), "MANUAL_WIRE");
      occurrence.recordPayoutAdvance(input.amount(), reference, input.reason(), manager.id());
    } catch (IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "INSPECTOR_ADVANCE_UNAVAILABLE", ex.getMessage());
    } catch (IllegalArgumentException ex) {
      throw failure(HttpStatus.BAD_REQUEST, "INSPECTOR_ADVANCE_INVALID", ex.getMessage());
    }
    occurrences.saveAndFlush(occurrence);
    if (events != null) {
      events.publishEvent(
          new InspectorPayoutSettledEvent(
              occurrence.getId(),
              request.getId(),
              occurrence.getInspectionId(),
              occurrence.getInspectorId(),
              request.getAssignedManagerId(),
              reference,
              input.amount(),
              "MANUAL_WIRE",
              false,
              DemoClock.now(),
              true));
    }
    recordFinanceAudit(
        manager.id(),
        "SERVICE_OCCURRENCE",
        occurrenceId,
        "PAYOUT_ADVANCED",
        "RECORDED",
        "amount=" + input.amount() + ",ref=" + reference);
    return OccurrenceFinanceResponse.forManager(occurrence, requireReceivables(), bank);
  }

  /** Manager manually records external bank transfer payout to the assigned Inspector. */
  @Transactional
  public ServiceRequestResponse recordPayoutFromWeb(
      UUID actorId, UUID requestId, UUID occurrenceId, RecordOccurrencePayoutRequest input) {
    if (input.proof() == null) {
      requireMockPaymentEnabled();
      var manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
      requireRequestForManagerLocked(manager, requestId);
      var o = requireOccurrenceLocked(requestId, occurrenceId);
      if (o.getPayoutOrderCode() == null
          || !input.payoutReference().equals("SEPAY-" + o.getPayoutOrderCode()))
        throw failure(
            HttpStatus.BAD_REQUEST, "PROOF_REQUIRED", "A bank transfer receipt is required");
    }
    return recordOccurrencePayout(actorId, requestId, occurrenceId, input);
  }

  @Transactional
  public ServiceRequestResponse recordOccurrencePayout(
      UUID actorId, UUID requestId, UUID occurrenceId, RecordOccurrencePayoutRequest input) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    ServiceRequest request = requireRequestForManagerLocked(manager, requestId);
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    if (occurrence.getPayout() == null) {
      throw failure(
          HttpStatus.CONFLICT, "INSPECTOR_PAYOUT_UNAVAILABLE", "Inspector payout is not available");
    }
    if ("FULL".equals(occurrence.getRefundStatus())
        && occurrence.getInspectorPayoutTransferDue().signum() <= 0) {
      throw failure(HttpStatus.CONFLICT, "PAYOUT_NOT_DUE", "No remaining Inspector payment");
    }
    boolean overdueAdvance =
        occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAYMENT_DUE
            && paymentPolicy.get().allowsAdvance(occurrence, DemoClock.now());
    if (occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAID && !overdueAdvance) {
      throw failure(
          HttpStatus.CONFLICT, "CUSTOMER_PAYMENT_REQUIRED", CUSTOMER_PAYMENT_REQUIRED_DETAIL);
    }
    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID
        && occurrence.getPayoutStatus()
            == ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING) {
      occurrence.markPayoutEligible();
    }
    if (occurrence.getInspectorId() == null) {
      throw failure(
          HttpStatus.CONFLICT, "INSPECTOR_NOT_ASSIGNED", "No inspector assigned to receive payout");
    }
    UserAccess.PayoutBankDetails bankDetails =
        users.findInspectorPayoutBankDetails(occurrence.getInspectorId()).orElse(null);
    if (bankDetails == null || !bankDetails.isComplete()) {
      throw failure(
          HttpStatus.CONFLICT,
          "INSPECTOR_PAYOUT_BANK_INFO_REQUIRED",
          "Inspector must enter payout bank account details before Manager can settle payout");
    }

    String normalizedPayoutRef =
        input.payoutReference() == null ? "" : input.payoutReference().trim();
    if (!normalizedPayoutRef.isEmpty()
        && (occurrences.existsOtherByPayoutReferenceIgnoreCase(
                occurrence.getId(), normalizedPayoutRef)
            || occurrences.existsPayoutAdvanceReference(normalizedPayoutRef))) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYOUT_REFERENCE_DUPLICATE",
          "External payout reference has already been used for another occurrence");
    }
    if (occurrence.getPayoutStatus() == ServiceRequestOccurrence.OccurrencePayoutStatus.PAID) {
      if (normalizedPayoutRef.equals(occurrence.getPayoutReference())) return toResponse(request);
      throw failure(HttpStatus.CONFLICT, "PAYOUT_ALREADY_SETTLED", "Inspector already paid");
    }
    if (input.proof() != null) {
      checkManualReference(normalizedPayoutRef);
      storeProof(occurrenceId, actorId, "PAYOUT", normalizedPayoutRef, input.proof(), bankDetails);
      occurrence
          .getPayout()
          .snapshotRecipient(
              bankDetails.bankName(),
              bankDetails.accountNumber(),
              bankDetails.accountHolder(),
              "MANUAL_WIRE");
    }
    java.math.BigDecimal transferAmount = occurrence.getInspectorPayoutTransferDue();
    try {
      if (overdueAdvance) {
        occurrence.confirmOverdueAdvancePayout(
            normalizedPayoutRef,
            "Platform advance payout for overdue Customer payment",
            manager.id());
      } else {
        occurrence.recordPayout(normalizedPayoutRef, manager.id());
      }
    } catch (IllegalStateException ex) {
      throw failure(HttpStatus.CONFLICT, "PAYOUT_RECORD_INVALID", ex.getMessage());
    }
    occurrences.saveAndFlush(occurrence);
    if (events != null) {
      String payoutMethod =
          occurrence.getPayoutOrderCode() != null
                  || normalizedPayoutRef.toUpperCase(java.util.Locale.ROOT).startsWith("SEPAY")
              ? "SEPAY"
              : "MANUAL_WIRE";
      events.publishEvent(
          new InspectorPayoutSettledEvent(
              occurrence.getId(),
              request.getId(),
              occurrence.getInspectionId(),
              occurrence.getInspectorId(),
              request.getAssignedManagerId(),
              input.payoutReference(),
              transferAmount,
              payoutMethod,
              false,
              DemoClock.now(),
              overdueAdvance));
    }
    recordFinanceAudit(
        manager.id(),
        "SERVICE_OCCURRENCE",
        occurrence.getId(),
        overdueAdvance ? "PAYOUT_ADVANCED" : "PAYOUT_SETTLED",
        overdueAdvance ? "RECORDED" : "PAID",
        "amount=" + transferAmount + ",ref=" + normalizedPayoutRef);
    return toResponse(request);
  }

  /** Retrieves role-scoped financial details for an occurrence. */
  @Transactional
  public CollectionResponse collection(
      UUID actorId, UUID requestId, UUID occurrenceId, CollectionPlanRequest input) {
    var actor = requireActor(actorId, null);
    if (input != null || !actor.hasRole(Roles.ADMIN)) {
      if (!actor.hasRole(Roles.MANAGER)) throw forbidden();
      requireAssignedManager(requireRequestForActor(actor, requestId), actor);
    }
    var o =
        (input == null
                ? occurrences.findById(occurrenceId)
                : occurrences.findWithLockById(occurrenceId))
            .filter(row -> requestId.equals(row.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    var now = DemoClock.now();
    int days = PaymentDueExpiryService.daysOverdue(o, now);
    var policy = paymentPolicy.get();
    if (input != null) {
      if (days < policy.planDays())
        throw failure(
            HttpStatus.CONFLICT,
            "COLLECTION_NOT_DUE",
            "An outstanding balance overdue by at least "
                + policy.planDays()
                + " days is required");
      if (!input.nextReview().isAfter(now.atZone(PaymentDueExpiryService.VN).toLocalDate()))
        throw failure(
            HttpStatus.BAD_REQUEST, "INVALID_NEXT_REVIEW", "Next review must be after today");
      jdbcTemplate.update(
          """
        INSERT INTO audit_events(actor_user_id,action,aggregate_type,aggregate_id,after_status,safe_metadata,created_at)
        VALUES (?,'MF4_COLLECTION_PLAN','SERVICE_OCCURRENCE',?,'FOLLOW_UP',
          jsonb_build_object('plan',?::text,'owner',?::text,'nextReview',?::text),CURRENT_TIMESTAMP)
        """,
          actorId,
          occurrenceId,
          input.plan().strip(),
          input.owner().strip(),
          input.nextReview().toString());
    }
    var status =
        PaymentDueExpiryService.hasOverdueBalance(o, now) && days >= policy.advanceDays()
            ? PaymentDueExpiryService.advanceStatus(o, now, users)
            : AdvanceStatus.NONE;
    return new CollectionResponse(
        days,
        policy.advanceDays(),
        policy.planDays(),
        policy.restrictionDays(),
        days >= policy.restrictionDays(),
        status,
        status == AdvanceStatus.PENDING ? "SDIPAY" + o.getPayoutOrderCode() : null,
        PaymentCollectionHistory.load(jdbcTemplate, occurrenceId));
  }

  @Transactional(readOnly = true)
  public OccurrenceFinanceResponse getOccurrenceFinance(
      UUID actorId, UUID requestId, UUID occurrenceId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request;
    if (actor.hasRole(Roles.INSPECTOR) || actor.hasRole(Roles.ADMIN)) {
      request =
          requests
              .findById(requestId)
              .orElseThrow(
                  () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
    } else {
      request = requireRequestForActor(actor, requestId);
    }
    if (actor.hasRole(Roles.MANAGER) && !actor.hasRole(Roles.ADMIN)) {
      requireAssignedManager(request, actor);
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));

    UserAccess.PayoutBankDetails bankDetails =
        occurrence.getInspectorId() != null
            ? users.findInspectorPayoutBankDetails(occurrence.getInspectorId()).orElse(null)
            : null;
    if (actor.hasRole(Roles.MANAGER) || actor.hasRole(Roles.ADMIN)) {
      return OccurrenceFinanceResponse.forManager(occurrence, requireReceivables(), bankDetails);
    }
    if (actor.hasRole(Roles.CUSTOMER)
        && actor.ownerCustomerId() != null
        && actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      return OccurrenceFinanceResponse.forCustomer(occurrence);
    }
    if (actor.hasRole(Roles.INSPECTOR) && actor.id().equals(occurrence.getInspectorId())) {
      return OccurrenceFinanceResponse.forInspector(occurrence, bankDetails);
    }
    throw forbidden();
  }

  @Transactional(readOnly = true)
  public FinanceHistoryPageResponse customerFinanceHistory(UUID actorId, int page, int size) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.CUSTOMER);
    return financeHistoryPage(actor, page, size, true, null, null, null, null, null, null);
  }

  @Transactional(readOnly = true)
  public FinanceHistoryPageResponse customerFinanceHistory(
      UUID actorId,
      int page,
      int size,
      String status,
      String kind,
      String method,
      String search,
      LocalDate from,
      LocalDate to) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.CUSTOMER);
    return financeHistoryPage(actor, page, size, true, status, kind, method, search, from, to);
  }

  @Transactional(readOnly = true)
  public FinanceHistoryPageResponse inspectorFinanceHistory(UUID actorId, int page, int size) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.INSPECTOR);
    return financeHistoryPage(actor, page, size, false, null, null, null, null, null, null);
  }

  @Transactional(readOnly = true)
  public FinanceHistoryPageResponse inspectorFinanceHistory(
      UUID actorId,
      int page,
      int size,
      String status,
      String kind,
      String method,
      String search,
      LocalDate from,
      LocalDate to) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.INSPECTOR);
    return financeHistoryPage(actor, page, size, false, status, kind, method, search, from, to);
  }

  private FinanceHistoryPageResponse financeHistoryPage(
      UserAccess.ActiveUser actor,
      int page,
      int size,
      boolean customer,
      String statusFilter,
      String kindFilter,
      String methodFilter,
      String searchFilter,
      LocalDate from,
      LocalDate to) {
    if (page < 0 || size < 1 || size > 100) {
      throw failure(
          HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Page must be nonnegative and size 1-100");
    }
    boolean filtered =
        hasAnyFinanceFilter(statusFilter, kindFilter, methodFilter, searchFilter, from, to);
    org.springframework.data.domain.Pageable pageable =
        filtered
            ? org.springframework.data.domain.Pageable.unpaged()
            : org.springframework.data.domain.PageRequest.of(page, size);
    var result =
        customer
            ? occurrences.pagePaidByCustomer(actor.ownerCustomerId(), pageable)
            : occurrences.pagePaidByInspector(actor.id(), pageable);
    List<FinanceHistoryItemResponse> content =
        result.getContent().stream()
            .map(occurrence -> mapFinanceHistoryItem(occurrence, actor, customer))
            .filter(
                item ->
                    matchesFinanceFilter(
                        item.status(),
                        customer ? "SETTLEMENT" : "PAYOUT",
                        item.paymentMethod(),
                        item.confirmedAt(),
                        item.assetName(),
                        item.counterpartyName(),
                        item.requestDescription(),
                        item.reference(),
                        statusFilter,
                        kindFilter,
                        methodFilter,
                        searchFilter,
                        from,
                        to))
            .toList();
    List<ContractDepositHistoryItemResponse> contractDeposits =
        customer && requests != null
            ? buildContractDepositHistoryItems(
                    requests
                        .findByOwnerCustomerIdAndDepositStatusOrderByDepositConfirmedAtDesc(
                            actor.ownerCustomerId(), ServiceRequest.DepositStatus.PAID)
                        .stream()
                        .toList(),
                    new HashMap<>(),
                    ignored -> actor.fullName())
                .stream()
                .filter(
                    dep ->
                        matchesFinanceFilter(
                            "PAID",
                            "DEPOSIT",
                            dep.depositMethod(),
                            dep.confirmedAt(),
                            dep.assetName(),
                            dep.customerName(),
                            dep.requestDescription(),
                            dep.reference(),
                            statusFilter,
                            kindFilter,
                            methodFilter,
                            searchFilter,
                            from,
                            to))
                .toList()
            : List.of();
    List<FinanceHistoryItemResponse> pendingItems =
        customer
            ? buildPendingCustomerFinanceItems(
                actor, statusFilter, kindFilter, methodFilter, searchFilter, from, to)
            : List.of();
    long effectiveTotal =
        hasAnyFinanceFilter(statusFilter, kindFilter, methodFilter, searchFilter, from, to)
            ? content.size()
            : result.getTotalElements();
    return FinanceHistoryPageResponse.of(
        filtered ? content.stream().skip((long) page * size).limit(size).toList() : content,
        effectiveTotal,
        page,
        size,
        contractDeposits,
        pendingItems);
  }

  private FinanceHistoryItemResponse mapFinanceHistoryItem(
      ServiceRequestOccurrence occurrence, UserAccess.ActiveUser actor, boolean customer) {
    ServiceRequest request = requests.findById(occurrence.getRequestId()).orElse(null);
    UUID assetId =
        occurrence.getAssetId() != null
            ? occurrence.getAssetId()
            : (request != null ? request.getAssetId() : null);
    String assetName =
        assetId != null ? assets.findById(assetId).map(Asset::getName).orElse(null) : null;
    UUID counterpartyId = customer ? occurrence.getInspectorId() : actor.ownerCustomerId();
    String counterpartyName =
        counterpartyId != null
            ? users.findActiveUser(counterpartyId).map(UserAccess.ActiveUser::fullName).orElse(null)
            : null;
    if (!customer && request != null) {
      counterpartyId = request.getOwnerCustomerId();
      counterpartyName =
          users.findActiveUser(counterpartyId).map(UserAccess.ActiveUser::fullName).orElse(null);
    }
    return customer
        ? FinanceHistoryItemResponse.customer(
            occurrence,
            request != null ? request.getDescription() : null,
            assetId,
            assetName,
            counterpartyId,
            counterpartyName)
        : FinanceHistoryItemResponse.inspector(
            occurrence,
            request != null ? request.getDescription() : null,
            assetId,
            assetName,
            counterpartyId,
            counterpartyName);
  }

  private List<FinanceHistoryItemResponse> buildPendingCustomerFinanceItems(
      UserAccess.ActiveUser actor,
      String statusFilter,
      String kindFilter,
      String methodFilter,
      String searchFilter,
      LocalDate from,
      LocalDate to) {
    if (occurrences == null) {
      return List.of();
    }
    List<ServiceRequestOccurrence> pending =
        occurrences.findPendingOrDueByCustomer(actor.ownerCustomerId());
    if (pending == null || pending.isEmpty()) {
      return List.of();
    }
    List<FinanceHistoryItemResponse> matching = new ArrayList<>();
    for (ServiceRequestOccurrence occurrence : pending) {
      var item = mapFinanceHistoryItem(occurrence, actor, true);
      if (matchesFinanceFilter(
          item.status(),
          "SETTLEMENT",
          item.paymentMethod(),
          occurrence.getPaymentDueAt(),
          item.assetName(),
          item.counterpartyName(),
          item.requestDescription(),
          item.reference(),
          statusFilter,
          kindFilter,
          methodFilter,
          searchFilter,
          from,
          to)) {
        matching.add(item);
      }
    }
    return matching;
  }

  private List<ContractDepositHistoryItemResponse> buildContractDepositHistoryItems(
      List<ServiceRequest> depositRequests,
      Map<UUID, String> assetNameCache,
      java.util.function.Function<ServiceRequest, String> customerNameResolver) {
    if (depositRequests == null || depositRequests.isEmpty()) {
      return List.of();
    }
    return depositRequests.stream()
        .filter(req -> req.getDepositAmount() != null && req.getDepositAmount().signum() > 0)
        .map(
            req -> {
              List<UUID> assetIds = resolveRequestAssetIds(req);
              String assetName =
                  assetIds.stream()
                      .map(
                          id ->
                              assets != null
                                  ? assetNameCache.computeIfAbsent(
                                      id,
                                      key -> assets.findById(key).map(Asset::getName).orElse(null))
                                  : null)
                      .filter(StringUtils::hasText)
                      .distinct()
                      .collect(java.util.stream.Collectors.joining(", "));
              if (!StringUtils.hasText(assetName)) {
                assetName = null;
              }
              List<ServiceRequestOccurrence> reqOccurrences =
                  occurrences != null && req.getId() != null
                      ? occurrences.findByRequestIdOrderByOccurrenceIndexAsc(req.getId())
                      : List.of();
              ServiceRequestQuote quote =
                  quotes != null && req.getId() != null
                      ? quotes.findByRequestId(req.getId()).orElse(null)
                      : null;
              BigDecimal contractTotal = computeTotalContractAmount(req, reqOccurrences, quote);
              int occurrenceCount = resolveDepositOccurrenceCount(req, reqOccurrences);
              return ContractDepositHistoryItemResponse.from(
                  req,
                  assetName,
                  customerNameResolver.apply(req),
                  contractTotal != null && contractTotal.signum() > 0 ? contractTotal : null,
                  occurrenceCount);
            })
        .toList();
  }

  private int resolveDepositOccurrenceCount(
      ServiceRequest request, List<ServiceRequestOccurrence> requestOccurrences) {
    if (requestOccurrences != null && !requestOccurrences.isEmpty()) {
      long activeCount =
          requestOccurrences.stream()
              .filter(occ -> occ.getStatus() != ServiceRequestOccurrence.OccurrenceStatus.CANCELLED)
              .count();
      if (activeCount > 0) {
        return (int) activeCount;
      }
    }
    int buildingCount = Math.max(1, resolveRequestAssetIds(request).size());
    if (request.getRequestType() == RequestType.RECURRING && request.getOccurrenceCount() != null) {
      return Math.max(1, request.getOccurrenceCount()) * buildingCount;
    }
    return buildingCount;
  }

  @Transactional(readOnly = true)
  public OccurrenceFinanceResponse customerFinanceHistoryDetail(UUID actorId, UUID occurrenceId) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.CUSTOMER);
    ServiceRequestOccurrence occurrence =
        occurrences
            .findPaidByCustomer(actor.ownerCustomerId(), occurrenceId)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Payment not found"));
    return OccurrenceFinanceResponse.forCustomer(occurrence);
  }

  @Transactional(readOnly = true)
  public OccurrenceFinanceResponse inspectorFinanceHistoryDetail(UUID actorId, UUID occurrenceId) {
    UserAccess.ActiveUser actor = requireActor(actorId, Mf2ActorPolicy.ActorKind.INSPECTOR);
    ServiceRequestOccurrence occurrence =
        occurrences
            .findPaidByInspector(actor.id(), occurrenceId)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, "PAYOUT_NOT_FOUND", "Payout not found"));
    return OccurrenceFinanceResponse.forInspector(occurrence);
  }

  /**
   * Manager view of platform revenue inflows and earned commissions, or payout-trackable records.
   */
  @Transactional(readOnly = true)
  public ManagerFinanceHistoryResponse managerFinanceHistory(UUID actorId, int page, int size) {
    return managerFinanceHistory(actorId, page, size, "REVENUE");
  }

  /**
   * Platform-wide settled financial overview and paginated transaction log for Managers or Admins.
   */
  @Transactional(readOnly = true)
  public ManagerFinanceHistoryResponse managerFinanceHistory(
      UUID actorId, int page, int size, String scope) {
    return managerFinanceHistory(actorId, page, size, scope, null, null, null, null, null, null);
  }

  @Transactional(readOnly = true)
  public ManagerFinanceHistoryResponse managerFinanceHistory(
      UUID actorId,
      int page,
      int size,
      String scope,
      String statusFilter,
      String kindFilter,
      String methodFilter,
      String searchFilter,
      LocalDate from,
      LocalDate to) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (!actor.hasRole(Roles.MANAGER) && !actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (page < 0 || size < 1 || size > 100) {
      throw failure(
          HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Page must be nonnegative and size 1-100");
    }
    boolean payoutsScope = "PAYOUTS".equalsIgnoreCase(scope);
    List<ServiceRequestOccurrence> allRecords =
        payoutsScope
            ? occurrences.findAllPayoutTrackableForManager()
            : occurrences.findAllCollectedOrDisbursedForManager();

    var source = financeSource(actor, allRecords, payoutsScope);
    List<ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem> content =
        source.items().stream()
            .filter(x -> payoutsScope || "PAID".equals(x.paymentStatus()))
            .sorted(
                payoutsScope
                    ? (left, right) -> 0
                    : java.util.Comparator.comparing(
                            ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem
                                ::paymentConfirmedAt,
                            java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()))
                        .thenComparing(
                            ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem::occurrenceId,
                            java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
            .filter(
                item ->
                    matchesFinanceFilter(
                        payoutsScope ? item.payoutStatus() : item.paymentStatus(),
                        payoutsScope ? "PAYOUT" : "SETTLEMENT",
                        item.paymentMethod(),
                        payoutsScope ? item.payoutRecordedAt() : item.paymentConfirmedAt(),
                        item.assetName(),
                        item.customerName(),
                        item.inspectorName(),
                        item.paymentReference(),
                        statusFilter,
                        kindFilter,
                        methodFilter,
                        searchFilter,
                        from,
                        to))
            .toList();

    var contractDeposits =
        source.deposits().stream()
            .filter(
                dep ->
                    matchesFinanceFilter(
                        "PAID",
                        "DEPOSIT",
                        dep.depositMethod(),
                        dep.confirmedAt(),
                        dep.assetName(),
                        dep.customerName(),
                        dep.requestDescription(),
                        dep.reference(),
                        statusFilter,
                        kindFilter,
                        methodFilter,
                        searchFilter,
                        from,
                        to))
            .toList();

    boolean filtered =
        hasAnyFinanceFilter(statusFilter, kindFilter, methodFilter, searchFilter, from, to);
    var ids =
        content.stream()
            .map(ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem::occurrenceId)
            .collect(java.util.stream.Collectors.toSet());
    var included =
        filtered
            ? source.occurrences().stream().filter(x -> ids.contains(x.getId())).toList()
            : source.occurrences();
    var summary = ManagerFinanceHistoryResponse.summarize(included, contractDeposits);
    return new ManagerFinanceHistoryResponse(
        summary,
        content.stream().skip((long) page * size).limit(size).toList(),
        source.avatars(),
        content.size(),
        page,
        size,
        contractDeposits);
  }

  private record FinanceSource(
      List<ServiceRequestOccurrence> occurrences,
      List<ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem> items,
      List<ContractDepositHistoryItemResponse> deposits,
      Map<UUID, String> avatars) {}

  @Transactional(readOnly = true)
  public CashLedgerResponse cashLedger(
      UUID actorId, int page, int size, Map<String, String> filters) {
    var actor = requireActor(actorId, null);
    if (!actor.hasRole(Roles.ADMIN) && !actor.hasRole(Roles.MANAGER)) throw forbidden();
    if (page < 0 || size < 1 || size > 100)
      throw failure(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Invalid page");
    var source = financeSource(actor, occurrences.findAllCollectedOrDisbursedForManager(), false);
    var proofs = new java.util.HashSet<CashLedger.ProofKey>();
    jdbcTemplate.query(
        "SELECT occurrence_id,kind,reference FROM finance_transfer_proofs",
        (org.springframework.jdbc.core.RowCallbackHandler)
            rs ->
                proofs.add(
                    new CashLedger.ProofKey(
                        rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))));
    try {
      return CashLedger.build(
          source.occurrences(), source.items(), source.deposits(), proofs, filters, page, size);
    } catch (NumberFormatException | java.time.format.DateTimeParseException ex) {
      throw failure(HttpStatus.BAD_REQUEST, "INVALID_FILTER", "Invalid date or amount");
    }
  }

  private FinanceSource financeSource(
      UserAccess.ActiveUser actor, List<ServiceRequestOccurrence> records, boolean payoutsScope) {
    Map<UUID, ServiceRequest> requestCache = new HashMap<>();
    List<ServiceRequestOccurrence> allRecords =
        records.stream()
            .filter(
                o -> {
                  var req =
                      requestCache.computeIfAbsent(
                          o.getRequestId(), id -> requests.findById(id).orElse(null));
                  return actor.hasRole(Roles.ADMIN)
                      || (req != null && actor.id().equals(req.getAssignedManagerId()));
                })
            .toList();
    java.util.Map<UUID, String> assetNameCache = new java.util.HashMap<>();
    Map<UUID, Optional<UserAccess.ActiveUser>> customerCache = new HashMap<>();
    Map<UUID, String> inspectorNameCache = new HashMap<>();

    List<ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem> mappedContent =
        allRecords.stream()
            .map(
                occurrence -> {
                  ServiceRequest request =
                      requestCache.computeIfAbsent(
                          occurrence.getRequestId(), id -> requests.findById(id).orElse(null));
                  UUID assetId =
                      occurrence.getAssetId() != null
                          ? occurrence.getAssetId()
                          : (request != null ? request.getAssetId() : null);
                  String assetName =
                      assetId != null
                          ? assetNameCache.computeIfAbsent(
                              assetId, id -> assets.findById(id).map(Asset::getName).orElse(null))
                          : null;
                  UUID customerId = request != null ? request.getOwnerCustomerId() : null;
                  UserAccess.ActiveUser customer =
                      customerId != null
                          ? customerCache
                              .computeIfAbsent(customerId, users::findActiveUser)
                              .orElse(null)
                          : null;
                  UUID inspectorId = occurrence.getInspectorId();
                  String inspectorName =
                      inspectorId != null
                          ? inspectorNameCache.computeIfAbsent(
                              inspectorId,
                              id ->
                                  users
                                      .findActiveUser(id)
                                      .map(UserAccess.ActiveUser::fullName)
                                      .orElse(null))
                          : null;
                  return ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem.from(
                      occurrence,
                      request != null ? request.getDescription() : null,
                      assetId,
                      assetName,
                      customerId,
                      customer != null ? customer.fullName() : null,
                      inspectorId,
                      inspectorName);
                })
            .toList();

    Map<UUID, String> customerAvatarUrls = new HashMap<>();
    List<ContractDepositHistoryItemResponse> contractDeposits = List.of();
    if (!payoutsScope) {
      if (requests != null) {
        contractDeposits =
            buildContractDepositHistoryItems(
                requests
                    .findByDepositStatusOrderByDepositConfirmedAtDesc(
                        ServiceRequest.DepositStatus.PAID)
                    .stream()
                    .filter(
                        r ->
                            actor.hasRole(Roles.ADMIN)
                                || actor.id().equals(r.getAssignedManagerId()))
                    .toList(),
                assetNameCache,
                req -> {
                  UUID customerId = req.getOwnerCustomerId();
                  UserAccess.ActiveUser customer =
                      customerId != null
                          ? customerCache
                              .computeIfAbsent(customerId, users::findActiveUser)
                              .orElse(null)
                          : null;
                  return customer != null ? customer.fullName() : null;
                });
      }
      customerCache.forEach(
          (id, customer) ->
              customer
                  .map(UserAccess.ActiveUser::avatarUrl)
                  .filter(url -> !url.isBlank())
                  .ifPresent(url -> customerAvatarUrls.put(id, url)));
    }
    return new FinanceSource(allRecords, mappedContent, contractDeposits, customerAvatarUrls);
  }

  @Transactional(readOnly = true)
  public List<AdminInvoiceResponse> adminInvoices(UUID actorId) {
    if (!requireActor(actorId, null).hasRole(Roles.ADMIN)) throw forbidden();
    return occurrences.findAdminInvoices();
  }

  /** Manager or Admin read-only financial breakdown detail for a single occurrence. */
  @Transactional(readOnly = true)
  public OccurrenceFinanceResponse managerFinanceHistoryDetail(UUID actorId, UUID occurrenceId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (!actor.hasRole(Roles.MANAGER) && !actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findFinanceHistoryByIdForManager(occurrenceId)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Payment not found"));
    requireScopedFinancialRequest(actorId, occurrence.getRequestId());
    UserAccess.PayoutBankDetails bankDetails =
        occurrence.getInspectorId() != null
            ? users.findInspectorPayoutBankDetails(occurrence.getInspectorId()).orElse(null)
            : null;
    return OccurrenceFinanceResponse.forManager(occurrence, requireReceivables(), bankDetails);
  }

  private void markPayoutEligibleAfterCustomerPayment(ServiceRequestOccurrence occurrence) {
    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID
        && occurrence.getPayoutStatus()
            == ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING) {
      occurrence.markPayoutEligible();
    }
  }

  /** Customer creates a Sepay VietQR payment code for an occurrence awaiting payment. */
  @Transactional
  public SepayPaymentLinkResponse createSepayPaymentLink(
      UUID actorId, UUID requestId, UUID occurrenceId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));

    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID) {
      // Already settled: nothing to pay, so return the recorded order without a fresh QR.
      long existingOrderCode =
          occurrence.getGatewayOrderCode() != null ? occurrence.getGatewayOrderCode() : 0L;
      return new SepayPaymentLinkResponse(
          existingOrderCode,
          null,
          "SDI" + existingOrderCode,
          occurrence.getTotalPrice() != null ? occurrence.getTotalPrice().longValue() : 0,
          String.valueOf(existingOrderCode));
    }

    if (occurrence.getReportAcceptedAt() == null
        || occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYMENT_NOT_DUE",
          "Customer must accept the published report before payment link can be created");
    }
    if (occurrence.getCurrency() != null && !"VND".equalsIgnoreCase(occurrence.getCurrency())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "CURRENCY_UNSUPPORTED",
          "Sepay online checkout is only supported for VND contracts. Currency is "
              + occurrence.getCurrency());
    }
    long amount = toGatewayAmountVnd(occurrence.getRemainingBalanceDue());
    long orderCode;
    if (occurrence.getGatewayOrderCode() != null && occurrence.getGatewayOrderCode() > 0) {
      if ("VNPAY".equalsIgnoreCase(occurrence.getPaymentMethod())) {
        // Customer is switching from VNPay to VietQR/Sepay; release the unpaid VNPay order
        // immediately so switching works seamlessly without a manual reset.
        occurrence.clearUnpaidPaymentOrder(occurrence.getGatewayOrderCode(), "VNPAY");
        orderCode = generateUniqueGatewayOrderCode();
      } else if (!"SEPAY".equalsIgnoreCase(occurrence.getPaymentMethod())) {
        throw failure(
            HttpStatus.CONFLICT,
            "PAYMENT_ORDER_ALREADY_OPEN",
            "An unpaid order exists with another gateway. Resolve it before switching payment methods.");
      } else {
        orderCode = occurrence.getGatewayOrderCode();
      }
    } else {
      orderCode = generateUniqueGatewayOrderCode();
    }

    String description = "SDI OCC " + occurrence.getOccurrenceIndex();
    if (description.length() > 25) {
      description = description.substring(0, 25);
    }

    SepayGateway.SepayPaymentLink link =
        sepayGateway.createPaymentLink(orderCode, amount, description, null, null, null);

    occurrence.assignSepayOrder(orderCode, link.paymentLinkId());
    occurrences.saveAndFlush(occurrence);

    return new SepayPaymentLinkResponse(
        orderCode, link.checkoutUrl(), link.qrCode(), amount, link.paymentLinkId());
  }

  /**
   * Webhook applies verified Sepay online payment to a contract deposit (30%) or occurrence final
   * balance (remaining 70%).
   */
  @Transactional
  public void applySepayWebhookPayment(long orderCode, long amount, String reference) {
    Optional<ServiceRequestOccurrence> occOpt =
        occurrences.findWithLockByGatewayOrderCode(orderCode);
    if (occOpt.isEmpty()) {
      Optional<ServiceRequest> depositRequestOpt =
          requests != null ? requests.findWithLockByDepositOrderCode(orderCode) : Optional.empty();
      if (depositRequestOpt.isPresent()) {
        applySepayWebhookDeposit(depositRequestOpt.get(), orderCode, amount, reference);
        return;
      }
      throw failure(
          HttpStatus.NOT_FOUND,
          "OCCURRENCE_NOT_FOUND",
          "Occurrence with orderCode " + orderCode + " not found");
    }
    ServiceRequestOccurrence occurrence = occOpt.get();

    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID) {
      return; // Idempotent no-op
    }

    if (occurrence.getReportAcceptedAt() == null
        || occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE
        || !"SEPAY".equalsIgnoreCase(occurrence.getPaymentMethod())) {
      throw failure(
          HttpStatus.CONFLICT, "PAYMENT_NOT_PAYABLE", "Occurrence is not awaiting a Sepay payment");
    }

    java.math.BigDecimal expectedDue = occurrence.getRemainingBalanceDue();
    if (expectedDue == null || expectedDue.compareTo(java.math.BigDecimal.valueOf(amount)) != 0) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYMENT_AMOUNT_MISMATCH",
          "Payment amount "
              + amount
              + " does not match remaining occurrence balance "
              + expectedDue);
    }

    String paymentRef =
        (reference != null && !reference.isBlank()) ? reference.trim() : ("SEPAY-" + orderCode);
    occurrence.confirmOnlinePayment(paymentRef, expectedDue, "SEPAY");
    markPayoutEligibleAfterCustomerPayment(occurrence);
    occurrences.saveAndFlush(occurrence);
    publishPaymentSettled(occurrence);
  }

  private void applySepayWebhookDeposit(
      ServiceRequest request, long orderCode, long amount, String reference) {
    if (request.isDepositPaid()) {
      return;
    }
    if (!request.hasSignedContract() || !"SEPAY".equalsIgnoreCase(request.getDepositMethod())) {
      throw failure(
          HttpStatus.CONFLICT, "PAYMENT_NOT_PAYABLE", "Contract is not awaiting a Sepay deposit");
    }
    if (request.getDepositAmount() == null
        || request.getDepositAmount().compareTo(BigDecimal.valueOf(amount)) != 0) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYMENT_AMOUNT_MISMATCH",
          "Payment amount "
              + amount
              + " does not match agreed contract deposit "
              + request.getDepositAmount());
    }
    String paymentRef =
        (reference != null && !reference.isBlank()) ? reference.trim() : ("SEPAY-" + orderCode);
    request.confirmOnlineDeposit(paymentRef, request.getDepositAmount(), "SEPAY");
    requests.saveAndFlush(request);
    allocateDepositAcrossOccurrences(request);
    publishContractDepositSettled(request);
  }

  /** Customer or assigned Manager initiates Sepay VietQR checkout for the contract deposit. */
  @Transactional
  public SepayPaymentLinkResponse createDepositSepayLink(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }
    if (!request.hasSignedContract()
        || (request.getStatus() != ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED
            && request.getStatus() != ServiceRequest.ServiceRequestStatus.ASSIGNED)) {
      throw failure(
          HttpStatus.CONFLICT,
          "CONTRACT_REQUIRED",
          "Signed contract must be uploaded before deposit payment");
    }
    ensureDepositInitialized(request);
    if (request.isDepositPaid()) {
      long existingOrderCode =
          request.getDepositOrderCode() != null ? request.getDepositOrderCode() : 0L;
      long paidAmount =
          request.getDepositAmount() != null ? request.getDepositAmount().longValue() : 0L;
      return new SepayPaymentLinkResponse(
          existingOrderCode,
          null,
          "SDI" + existingOrderCode,
          paidAmount,
          String.valueOf(existingOrderCode));
    }
    long amount = toGatewayAmountVnd(request.getDepositAmount());
    long orderCode;
    if (request.getDepositOrderCode() != null && request.getDepositOrderCode() > 0) {
      if ("VNPAY".equalsIgnoreCase(request.getDepositMethod())) {
        request.clearUnpaidDepositOrder(request.getDepositOrderCode(), "VNPAY");
        orderCode = generateUniqueGatewayOrderCode();
      } else if (!"SEPAY".equalsIgnoreCase(request.getDepositMethod())) {
        throw failure(
            HttpStatus.CONFLICT,
            "PAYMENT_ORDER_ALREADY_OPEN",
            "An unpaid deposit order exists with another gateway.");
      } else {
        orderCode = request.getDepositOrderCode();
      }
    } else {
      orderCode = generateUniqueGatewayOrderCode();
    }
    String description = "SDI DEP " + request.getId().toString().substring(0, 8).toUpperCase();
    SepayGateway.SepayPaymentLink link =
        sepayGateway.createPaymentLink(orderCode, amount, description, null, null, null);
    request.assignDepositSepayOrder(orderCode);
    requests.saveAndFlush(request);
    return new SepayPaymentLinkResponse(
        orderCode, link.checkoutUrl(), link.qrCode(), amount, link.paymentLinkId());
  }

  /** Customer or assigned Manager initiates VNPay checkout for the contract deposit. */
  @Transactional
  public VnPayPaymentLinkResponse createDepositVnPayLink(
      UUID actorId, UUID requestId, String clientIp, boolean mobileClient) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }
    if (!request.hasSignedContract()
        || (request.getStatus() != ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED
            && request.getStatus() != ServiceRequest.ServiceRequestStatus.ASSIGNED)) {
      throw failure(
          HttpStatus.CONFLICT,
          "CONTRACT_REQUIRED",
          "Signed contract must be uploaded before deposit payment");
    }
    ensureDepositInitialized(request);
    if (request.isDepositPaid()) {
      long existingOrderCode =
          request.getDepositOrderCode() != null ? request.getDepositOrderCode() : 0L;
      long paidAmount =
          request.getDepositAmount() != null ? request.getDepositAmount().longValue() : 0L;
      return new VnPayPaymentLinkResponse(
          existingOrderCode, null, paidAmount, String.valueOf(existingOrderCode));
    }
    long amount = toGatewayAmountVnd(request.getDepositAmount());
    if (request.getDepositOrderCode() != null && request.getDepositOrderCode() > 0) {
      String existingMethod = request.getDepositMethod();
      if ("SEPAY".equalsIgnoreCase(existingMethod) || "VNPAY".equalsIgnoreCase(existingMethod)) {
        request.clearUnpaidDepositOrder(request.getDepositOrderCode(), existingMethod);
      } else {
        throw failure(
            HttpStatus.CONFLICT,
            "PAYMENT_ORDER_ALREADY_OPEN",
            "An unpaid deposit order exists with another gateway.");
      }
    }
    long orderCode = generateUniqueGatewayOrderCode();
    String description = "Dat coc hop dong SDI DEP ma " + orderCode;
    String returnUrl =
        vnPayGateway.resolveDepositReturnUrl(requestId.toString(), orderCode, mobileClient);
    VnPayGateway.VnPayPaymentLink link =
        vnPayGateway.createPaymentUrl(orderCode, amount, description, clientIp, returnUrl);
    request.assignDepositVnPayOrder(orderCode);
    requests.saveAndFlush(request);
    return new VnPayPaymentLinkResponse(
        link.orderCode(), link.checkoutUrl(), link.amount(), link.txnRef());
  }

  /** Clears an unpaid online deposit order so the payer can restart or switch channels. */
  @Transactional
  public ServiceRequestResponse cancelUnpaidDepositOrder(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }
    if (request.isDepositPaid()) {
      throw failure(
          HttpStatus.CONFLICT, "DEPOSIT_ALREADY_PAID", "Contract deposit has already been settled");
    }
    request.clearAnyUnpaidDepositOrder();
    requests.saveAndFlush(request);
    return toResponse(request);
  }

  /**
   * Scoped view/download of official contract deposit transaction proof (PDF receipt generated from
   * verified gateway state, or legacy stored proof in private MinIO if recorded).
   */
  @Transactional(readOnly = true)
  public DownloadedContract openDepositReceipt(UUID actorId, UUID requestId) {
    ServiceRequest request = requireScopedFinancialRequest(actorId, requestId);
    if (!request.isDepositPaid()) {
      throw failure(
          HttpStatus.NOT_FOUND,
          "DEPOSIT_RECEIPT_NOT_FOUND",
          "Contract deposit receipt is available after payment is confirmed");
    }
    if (request.hasDepositReceipt()) {
      EvidenceObjectStore store = objectStore.orElse(null);
      if (store != null) {
        try {
          InputStream stream = store.open(request.getDepositReceiptObjectKey());
          return new DownloadedContract(
              request.getDepositReceiptFileName(),
              request.getDepositReceiptContentType(),
              request.getDepositReceiptSizeBytes(),
              stream);
        } catch (IOException ignored) {
          // Fall back to rendering the official PDF receipt from stored deposit state
        }
      }
    }
    FinancialDocumentContext ctx = loadFinancialDocumentContext(request);
    try {
      byte[] pdfBytes =
          ContractDepositReceiptRenderer.render(
              request,
              ctx.assetLabels(),
              ctx.customerLabel(),
              ctx.totalContract(),
              Math.max(1, ctx.assetCount()),
              Math.max(1, ctx.activeCount()));
      String fileName = ContractDepositReceiptRenderer.defaultFileName(request);
      return new DownloadedContract(
          fileName, "application/pdf", (long) pdfBytes.length, new ByteArrayInputStream(pdfBytes));
    } catch (IOException exception) {
      throw failure(
          HttpStatus.INTERNAL_SERVER_ERROR,
          "DEPOSIT_RECEIPT_RENDER_FAILED",
          "Unable to render contract deposit receipt PDF");
    }
  }

  /**
   * Scoped view/download of a consolidated Contract Billing Statement PDF combining upfront deposit
   * and per-flight settlement balances for a confirmed contract.
   */
  @Transactional(readOnly = true)
  public DownloadedContract openContractStatement(UUID actorId, UUID requestId) {
    ServiceRequest request = requireScopedFinancialRequest(actorId, requestId);
    FinancialDocumentContext ctx = loadFinancialDocumentContext(request);
    boolean hasCommercialRecord =
        request.getAcceptedQuoteId() != null
            || request.isDepositPaid()
            || !ctx.occurrences().isEmpty();
    if (!hasCommercialRecord) {
      throw failure(
          HttpStatus.CONFLICT,
          "CONTRACT_STATEMENT_NOT_AVAILABLE",
          "Contract billing statement is available once commercial terms are accepted");
    }
    Map<UUID, String> occurrenceAssetLabels = new HashMap<>();
    for (ServiceRequestOccurrence occ : ctx.occurrences()) {
      UUID occAssetId = occ.getAssetId() != null ? occ.getAssetId() : request.getAssetId();
      if (occAssetId != null) {
        String label = ctx.assetLabelById().getOrDefault(occAssetId, occAssetId.toString());
        occurrenceAssetLabels.put(occ.getId(), label);
      }
    }
    try {
      byte[] pdfBytes =
          ContractStatementRenderer.render(
              request,
              ctx.assetLabels(),
              ctx.customerLabel(),
              ctx.totalContract(),
              Math.max(1, ctx.assetCount()),
              ctx.occurrences(),
              occurrenceAssetLabels);
      String fileName = ContractStatementRenderer.defaultFileName(request);
      return new DownloadedContract(
          fileName, "application/pdf", (long) pdfBytes.length, new ByteArrayInputStream(pdfBytes));
    } catch (IOException exception) {
      throw failure(
          HttpStatus.INTERNAL_SERVER_ERROR,
          "CONTRACT_STATEMENT_RENDER_FAILED",
          "Unable to render contract billing statement PDF");
    }
  }

  private ServiceRequest requireScopedFinancialRequest(UUID actorId, UUID requestId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (actor.hasRole(Roles.ADMIN)) {
      return requests
          .findById(requestId)
          .orElseThrow(
              () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
    }
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }
    return request;
  }

  private FinancialDocumentContext loadFinancialDocumentContext(ServiceRequest request) {
    List<UUID> requestAssetIds = resolveRequestAssetIds(request);
    Map<UUID, String> assetLabelById = new HashMap<>();
    for (UUID id : requestAssetIds) {
      String label =
          assets
              .findById(id)
              .map(asset -> asset.getName() + " (" + asset.getCode() + ")")
              .orElse(id.toString());
      assetLabelById.put(id, label);
    }
    List<ServiceRequestOccurrence> requestOccurrences =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId());
    for (ServiceRequestOccurrence occ : requestOccurrences) {
      UUID occAssetId = occ.getAssetId();
      if (occAssetId != null && !assetLabelById.containsKey(occAssetId)) {
        String label =
            assets
                .findById(occAssetId)
                .map(asset -> asset.getName() + " (" + asset.getCode() + ")")
                .orElse(occAssetId.toString());
        assetLabelById.put(occAssetId, label);
      }
    }
    List<String> assetLabels =
        requestAssetIds.stream().map(id -> assetLabelById.getOrDefault(id, id.toString())).toList();
    String customerLabel =
        users
            .findActiveUser(request.getOwnerCustomerId())
            .map(UserAccess.ActiveUser::fullName)
            .filter(StringUtils::hasText)
            .orElse(request.getOwnerCustomerId().toString());
    int activeCount =
        (int)
            requestOccurrences.stream()
                .filter(
                    occ -> occ.getStatus() != ServiceRequestOccurrence.OccurrenceStatus.CANCELLED)
                .count();
    ServiceRequestQuote quote = quotes.findByRequestId(request.getId()).orElse(null);
    BigDecimal totalContract = computeTotalContractAmount(request, requestOccurrences, quote);
    return new FinancialDocumentContext(
        assetLabels,
        assetLabelById,
        requestAssetIds.size(),
        customerLabel,
        requestOccurrences,
        activeCount,
        totalContract);
  }

  private record FinancialDocumentContext(
      List<String> assetLabels,
      Map<UUID, String> assetLabelById,
      int assetCount,
      String customerLabel,
      List<ServiceRequestOccurrence> occurrences,
      int activeCount,
      BigDecimal totalContract) {}

  private void ensureDepositInitialized(ServiceRequest request) {
    if (request.getDepositAmount() != null) {
      return;
    }
    ServiceRequestQuote quote = quotes.findByRequestId(request.getId()).orElse(null);
    initializeRequestDepositTerms(request, quote);
    requests.saveAndFlush(request);
  }

  private void initializeRequestDepositTerms(ServiceRequest request, ServiceRequestQuote quote) {
    List<ServiceRequestOccurrence> requestOccurrences =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId());
    BigDecimal totalContractAmount = computeTotalContractAmount(request, requestOccurrences, quote);
    if (totalContractAmount.signum() <= 0) {
      return;
    }
    request.initializeDepositTerms(resolveCurrentDepositRate(), totalContractAmount);
    if (request.isDepositPaid()) {
      allocateDepositAcrossOccurrences(request);
    }
  }

  private BigDecimal computeTotalContractAmount(
      ServiceRequest request,
      List<ServiceRequestOccurrence> requestOccurrences,
      ServiceRequestQuote quote) {
    BigDecimal totalContractAmount = BigDecimal.ZERO;
    for (ServiceRequestOccurrence occ : requestOccurrences) {
      if (occ.getStatus() != ServiceRequestOccurrence.OccurrenceStatus.CANCELLED
          && occ.getTotalPrice() != null) {
        totalContractAmount = totalContractAmount.add(occ.getTotalPrice());
      }
    }
    if (totalContractAmount.signum() <= 0 && quote != null && quote.getEffectivePrice() != null) {
      List<UUID> buildingIds = resolveRequestAssetIds(request);
      if (buildingIds.isEmpty() && request.getAssetId() != null) {
        buildingIds = List.of(request.getAssetId());
      }
      int buildingCount = Math.max(1, buildingIds.size());
      List<ServiceRequestQuoteItem> quoteLineItems =
          quoteItems != null && quoteItems.isPresent() && quote.getId() != null
              ? quoteItems.get().findByQuoteIdOrderBySortOrderAsc(quote.getId())
              : List.of();
      PerAssetQuotePricing.AllocationSummary pricingSummary =
          PerAssetQuotePricing.summarizeItems(
              buildingIds, quoteLineItems, Map.of(), quote.getEffectivePrice());
      int cycles =
          request.getRequestType() == RequestType.RECURRING && request.getOccurrenceCount() != null
              ? Math.max(1, request.getOccurrenceCount())
              : 1;
      if (pricingSummary.perAssetPricing() && requestOccurrences.isEmpty()) {
        totalContractAmount = pricingSummary.cycleTotalVnd().multiply(BigDecimal.valueOf(cycles));
      } else {
        int activeCount =
            requestOccurrences.isEmpty()
                ? cycles * buildingCount
                : (int)
                    requestOccurrences.stream()
                        .filter(
                            occ ->
                                occ.getStatus()
                                    != ServiceRequestOccurrence.OccurrenceStatus.CANCELLED)
                        .count();
        totalContractAmount =
            quote.getEffectivePrice().multiply(BigDecimal.valueOf(Math.max(1, activeCount)));
      }
    }
    return totalContractAmount;
  }

  private void allocateDepositAcrossOccurrences(ServiceRequest request) {
    if (request.getDepositAmount() == null) {
      return;
    }
    List<ServiceRequestOccurrence> activeOccurrences =
        occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId()).stream()
            .filter(occ -> occ.getStatus() != ServiceRequestOccurrence.OccurrenceStatus.CANCELLED)
            .toList();
    if (activeOccurrences.isEmpty()) {
      return;
    }
    BigDecimal depositTotal = request.getDepositAmount();
    BigDecimal rate = request.getDepositRate();
    BigDecimal allocatedSoFar = BigDecimal.ZERO;
    for (int i = 0; i < activeOccurrences.size(); i++) {
      ServiceRequestOccurrence occ = activeOccurrences.get(i);
      BigDecimal share;
      if (i == activeOccurrences.size() - 1) {
        share = depositTotal.subtract(allocatedSoFar).max(BigDecimal.ZERO);
      } else if (occ.getTotalPrice() != null && occ.getTotalPrice().signum() > 0) {
        share =
            occ.getTotalPrice()
                .multiply(rate)
                .divide(BigDecimal.valueOf(100), 0, java.math.RoundingMode.HALF_UP);
        if (allocatedSoFar.add(share).compareTo(depositTotal) > 0) {
          share = depositTotal.subtract(allocatedSoFar).max(BigDecimal.ZERO);
        }
      } else {
        share =
            depositTotal.divide(
                BigDecimal.valueOf(activeOccurrences.size()), 0, java.math.RoundingMode.HALF_UP);
      }
      allocatedSoFar = allocatedSoFar.add(share);
      occ.allocateDeposit(share);
    }
    occurrences.saveAll(activeOccurrences);
    occurrences.flush();
  }

  private void publishContractDepositSettled(ServiceRequest request) {
    if (request == null || request.getId() == null) {
      return;
    }
    recordFinanceAudit(
        request.getOwnerCustomerId(),
        "SERVICE_REQUEST",
        request.getId(),
        "DEPOSIT_SETTLED",
        "PAID",
        "method=" + request.getDepositMethod() + ",amount=" + request.getDepositAmount());
    if (events == null) {
      return;
    }
    events.publishEvent(
        new ContractDepositSettledEvent(
            request.getId(),
            request.getOwnerCustomerId(),
            request.getAssignedManagerId(),
            request.getDescription(),
            request.getDepositAmount(),
            request.getDepositRate(),
            request.getDepositMethod(),
            request.getDepositReference(),
            DemoClock.now()));
  }

  private void recordFinanceAudit(
      UUID actorId,
      String aggregateType,
      UUID aggregateId,
      String action,
      String outcome,
      String detail) {
    if (auditPort != null && auditPort.isPresent() && aggregateId != null) {
      UUID safeActorId =
          actorId != null && users != null && users.findActiveUser(actorId).isPresent()
              ? actorId
              : null;
      auditPort
          .get()
          .recordPlatformAction(safeActorId, aggregateType, aggregateId, action, outcome, detail);
    }
  }

  private static boolean hasAnyFinanceFilter(
      String status, String kind, String method, String search, LocalDate from, LocalDate to) {
    return (status != null && !status.isBlank())
        || (kind != null && !kind.isBlank())
        || (method != null && !method.isBlank())
        || (search != null && !search.isBlank())
        || from != null
        || to != null;
  }

  private static boolean matchesFinanceFilter(
      String itemStatus,
      String itemKind,
      String itemMethod,
      Instant itemTimestamp,
      String textA,
      String textB,
      String textC,
      String textD,
      String statusFilter,
      String kindFilter,
      String methodFilter,
      String searchFilter,
      LocalDate from,
      LocalDate to) {
    if (statusFilter != null
        && !statusFilter.isBlank()
        && !"ALL".equalsIgnoreCase(statusFilter.trim())) {
      if (itemStatus == null || !itemStatus.equalsIgnoreCase(statusFilter.trim())) {
        return false;
      }
    }
    if (kindFilter != null && !kindFilter.isBlank() && !"ALL".equalsIgnoreCase(kindFilter.trim())) {
      if (itemKind == null || !itemKind.equalsIgnoreCase(kindFilter.trim())) {
        return false;
      }
    }
    if (methodFilter != null
        && !methodFilter.isBlank()
        && !"ALL".equalsIgnoreCase(methodFilter.trim())) {
      if (itemMethod == null
          || !itemMethod.toUpperCase().contains(methodFilter.trim().toUpperCase())) {
        return false;
      }
    }
    if (from != null) {
      if (itemTimestamp == null) return false;
      LocalDate d = itemTimestamp.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
      if (d.isBefore(from)) return false;
    }
    if (to != null) {
      if (itemTimestamp == null) return false;
      LocalDate d = itemTimestamp.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
      if (d.isAfter(to)) return false;
    }
    if (searchFilter != null && !searchFilter.isBlank()) {
      String needle = searchFilter.trim().toLowerCase();
      String hay =
          String.join(
                  " ",
                  textA == null ? "" : textA,
                  textB == null ? "" : textB,
                  textC == null ? "" : textC,
                  textD == null ? "" : textD)
              .toLowerCase();
      if (!hay.contains(needle)) {
        return false;
      }
    }
    return true;
  }

  /** Customer creates a signed VNPay checkout URL for an occurrence awaiting payment. */
  @Transactional
  public VnPayPaymentLinkResponse createVnPayPaymentLink(
      UUID actorId, UUID requestId, UUID occurrenceId, String clientIp) {
    return createVnPayPaymentLink(actorId, requestId, occurrenceId, clientIp, false);
  }

  /**
   * Customer creates a signed VNPay checkout URL, optionally routing the browser return callback to
   * the mobile deep-link handler.
   */
  @Transactional
  public VnPayPaymentLinkResponse createVnPayPaymentLink(
      UUID actorId, UUID requestId, UUID occurrenceId, String clientIp, boolean mobileClient) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));

    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID) {
      long existingOrderCode =
          occurrence.getGatewayOrderCode() != null ? occurrence.getGatewayOrderCode() : 0L;
      long paidAmount =
          occurrence.getTotalPrice() != null ? occurrence.getTotalPrice().longValue() : 0L;
      return new VnPayPaymentLinkResponse(
          existingOrderCode, null, paidAmount, String.valueOf(existingOrderCode));
    }

    if (occurrence.getReportAcceptedAt() == null
        || occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYMENT_NOT_DUE",
          "Customer must accept the published report before payment link can be created");
    }
    if (occurrence.getCurrency() != null && !"VND".equalsIgnoreCase(occurrence.getCurrency())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "CURRENCY_UNSUPPORTED",
          "VNPay online checkout is only supported for VND contracts. Currency is "
              + occurrence.getCurrency());
    }
    long amount = toGatewayAmountVnd(occurrence.getRemainingBalanceDue());
    if (occurrence.getGatewayOrderCode() != null && occurrence.getGatewayOrderCode() > 0) {
      String existingMethod = occurrence.getPaymentMethod();
      if ("SEPAY".equalsIgnoreCase(existingMethod) || "VNPAY".equalsIgnoreCase(existingMethod)) {
        // Release the prior unpaid online checkout (whether switching from Sepay or retrying VNPay)
        // so opening a fresh VNPay checkout always works smoothly without a manual reset.
        occurrence.clearUnpaidPaymentOrder(occurrence.getGatewayOrderCode(), existingMethod);
      } else {
        throw failure(
            HttpStatus.CONFLICT,
            "PAYMENT_ORDER_ALREADY_OPEN",
            "An unpaid order exists with another gateway. Resolve it before switching payment methods.");
      }
    }
    long orderCode = generateUniqueGatewayOrderCode();

    String description =
        "Thanh toan dich vu kiem tra SDI OCC "
            + occurrence.getOccurrenceIndex()
            + " ma "
            + orderCode;
    String returnUrl =
        occurrence.getInspectionId() != null
            ? vnPayGateway.resolveReturnUrl(
                occurrence.getInspectionId().toString(), orderCode, mobileClient)
            : null;

    VnPayGateway.VnPayPaymentLink link =
        vnPayGateway.createPaymentUrl(orderCode, amount, description, clientIp, returnUrl);

    occurrence.assignVnPayOrder(orderCode);
    occurrences.saveAndFlush(occurrence);

    return new VnPayPaymentLinkResponse(
        link.orderCode(), link.checkoutUrl(), link.amount(), link.txnRef());
  }

  /**
   * Releases an unpaid VNPay order after VNPay reported a terminal failure (customer cancelled or
   * the checkout timed out) so the customer can start a new payment. Never touches a paid order.
   *
   * @return true when an open VNPay order was released
   */
  @Transactional
  public boolean releaseVnPayOrderAfterFailure(long orderCode) {
    Optional<ServiceRequestOccurrence> opt = occurrences.findWithLockByGatewayOrderCode(orderCode);
    if (opt.isEmpty()) {
      Optional<ServiceRequest> depositOpt =
          requests != null ? requests.findWithLockByDepositOrderCode(orderCode) : Optional.empty();
      if (depositOpt.isEmpty()) {
        return false;
      }
      ServiceRequest depositRequest = depositOpt.get();
      if (depositRequest.isDepositPaid()
          || !"VNPAY".equalsIgnoreCase(depositRequest.getDepositMethod())) {
        return false;
      }
      depositRequest.clearUnpaidDepositOrder(orderCode, "VNPAY");
      requests.saveAndFlush(depositRequest);
      return true;
    }
    ServiceRequestOccurrence occurrence = opt.get();
    if (occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE
        || !"VNPAY".equalsIgnoreCase(occurrence.getPaymentMethod())) {
      return false;
    }
    occurrence.clearUnpaidPaymentOrder(orderCode, "VNPAY");
    occurrences.saveAndFlush(occurrence);
    return true;
  }

  private static final java.security.SecureRandom ORDER_CODE_RANDOM =
      new java.security.SecureRandom();

  private long generateUniqueGatewayOrderCode() {
    for (int attempt = 0; attempt < 5; attempt++) {
      // 10-digit numeric code combining time and randomness to avoid same-millisecond collisions.
      long timePart = (System.currentTimeMillis() % 1_000_000L) * 1_000L;
      long randomPart = ORDER_CODE_RANDOM.nextInt(1_000);
      long candidate = 1_000_000_000L + timePart + randomPart;
      if (occurrences.findByGatewayOrderCode(candidate).isEmpty()
          && occurrences.findByPayoutOrderCode(candidate).isEmpty()
          && (requests == null || requests.findByDepositOrderCode(candidate).isEmpty())) {
        return candidate;
      }
    }
    throw failure(
        HttpStatus.SERVICE_UNAVAILABLE,
        "ORDER_CODE_GENERATION_FAILED",
        "Could not allocate a unique payment order code; please retry");
  }

  private long generateUniquePayoutOrderCode() {
    for (int attempt = 0; attempt < 5; attempt++) {
      long timePart = (System.currentTimeMillis() % 1_000_000L) * 1_000L;
      long randomPart = ORDER_CODE_RANDOM.nextInt(1_000);
      long candidate = 2_000_000_000L + timePart + randomPart;
      if (occurrences.findByPayoutOrderCode(candidate).isEmpty()
          && occurrences.findByGatewayOrderCode(candidate).isEmpty()
          && (requests == null || requests.findByDepositOrderCode(candidate).isEmpty())) {
        return candidate;
      }
    }
    throw failure(
        HttpStatus.SERVICE_UNAVAILABLE,
        "ORDER_CODE_GENERATION_FAILED",
        "Could not allocate a unique payout order code; please retry");
  }

  private static long toPayoutAmountVnd(java.math.BigDecimal netPayout) {
    if (netPayout == null || netPayout.compareTo(java.math.BigDecimal.ZERO) <= 0) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYOUT_AMOUNT_INVALID",
          "Inspector net payout amount must be greater than zero");
    }
    return netPayout.setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
  }

  private static long toGatewayAmountVnd(java.math.BigDecimal totalPrice) {
    if (totalPrice == null || totalPrice.compareTo(java.math.BigDecimal.ZERO) <= 0) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYMENT_AMOUNT_INVALID",
          "Occurrence total price must be greater than zero");
    }
    try {
      return totalPrice.stripTrailingZeros().longValueExact();
    } catch (ArithmeticException ex) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYMENT_AMOUNT_INVALID",
          "Online VND payment requires a whole-number amount without fractional digits: "
              + totalPrice);
    }
  }

  public enum VnPayApplyStatus {
    CONFIRMED,
    ALREADY_CONFIRMED,
    AMOUNT_MISMATCH,
    NOT_PAYABLE,
    NOT_FOUND
  }

  public record VnPayApplyResult(
      VnPayApplyStatus status, String inspectionId, String depositRequestId) {
    public VnPayApplyResult(VnPayApplyStatus status, String inspectionId) {
      this(status, inspectionId, null);
    }
  }

  /**
   * Applies verified VNPay Return/IPN payment notification to an occurrence or contract deposit.
   */
  @Transactional
  public VnPayApplyResult applyVnPayPayment(long orderCode, long amountVnd, String transactionNo) {
    Optional<ServiceRequestOccurrence> opt = occurrences.findWithLockByGatewayOrderCode(orderCode);
    if (opt.isEmpty()) {
      Optional<ServiceRequest> depositOpt =
          requests != null ? requests.findWithLockByDepositOrderCode(orderCode) : Optional.empty();
      if (depositOpt.isPresent()) {
        return applyVnPayDeposit(depositOpt.get(), orderCode, amountVnd, transactionNo);
      }
      return new VnPayApplyResult(VnPayApplyStatus.NOT_FOUND, null, null);
    }
    ServiceRequestOccurrence occurrence = opt.get();
    String inspectionId =
        occurrence.getInspectionId() != null ? occurrence.getInspectionId().toString() : null;

    java.math.BigDecimal expectedDue = occurrence.getRemainingBalanceDue();
    if (expectedDue == null
        || expectedDue.compareTo(java.math.BigDecimal.valueOf(amountVnd)) != 0) {
      return new VnPayApplyResult(VnPayApplyStatus.AMOUNT_MISMATCH, inspectionId);
    }

    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID) {
      return new VnPayApplyResult(VnPayApplyStatus.ALREADY_CONFIRMED, inspectionId);
    }

    if (occurrence.getReportAcceptedAt() == null
        || occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE
        || !"VNPAY".equalsIgnoreCase(occurrence.getPaymentMethod())) {
      return new VnPayApplyResult(VnPayApplyStatus.NOT_PAYABLE, inspectionId);
    }

    String paymentRef =
        (transactionNo != null && !transactionNo.isBlank())
            ? ("VNPAY-" + transactionNo.trim())
            : ("VNPAY-" + orderCode);
    occurrence.confirmOnlinePayment(paymentRef, expectedDue, "VNPAY");
    markPayoutEligibleAfterCustomerPayment(occurrence);
    occurrences.saveAndFlush(occurrence);
    publishPaymentSettled(occurrence);
    return new VnPayApplyResult(VnPayApplyStatus.CONFIRMED, inspectionId);
  }

  private VnPayApplyResult applyVnPayDeposit(
      ServiceRequest request, long orderCode, long amountVnd, String transactionNo) {
    String depositRequestId = request.getId().toString();
    if (request.getDepositAmount() == null
        || request.getDepositAmount().compareTo(BigDecimal.valueOf(amountVnd)) != 0) {
      return new VnPayApplyResult(VnPayApplyStatus.AMOUNT_MISMATCH, null, depositRequestId);
    }
    if (request.isDepositPaid()) {
      return new VnPayApplyResult(VnPayApplyStatus.ALREADY_CONFIRMED, null, depositRequestId);
    }
    if (!request.hasSignedContract() || !"VNPAY".equalsIgnoreCase(request.getDepositMethod())) {
      return new VnPayApplyResult(VnPayApplyStatus.NOT_PAYABLE, null, depositRequestId);
    }
    String paymentRef =
        (transactionNo != null && !transactionNo.isBlank())
            ? ("VNPAY-" + transactionNo.trim())
            : ("VNPAY-" + orderCode);
    request.confirmOnlineDeposit(paymentRef, request.getDepositAmount(), "VNPAY");
    requests.saveAndFlush(request);
    allocateDepositAcrossOccurrences(request);
    publishContractDepositSettled(request);
    return new VnPayApplyResult(VnPayApplyStatus.CONFIRMED, null, depositRequestId);
  }

  @Transactional(readOnly = true)
  public Optional<String> findInspectionIdByOrderCode(long orderCode) {
    return occurrences
        .findByGatewayOrderCode(orderCode)
        .map(ServiceRequestOccurrence::getInspectionId)
        .filter(java.util.Objects::nonNull)
        .map(UUID::toString);
  }

  @Transactional(readOnly = true)
  public Optional<String> findDepositRequestIdByOrderCode(long orderCode) {
    if (requests == null) {
      return Optional.empty();
    }
    return requests
        .findByDepositOrderCode(orderCode)
        .map(ServiceRequest::getId)
        .map(UUID::toString);
  }

  private void requireMockPaymentEnabled() {
    if (!mockPaymentEnabled) {
      throw forbidden();
    }
  }

  /**
   * Sandbox/dev helper to simulate Sepay deposit webhook settlement, mirroring occurrence mock-pay.
   */
  @Transactional
  public ServiceRequestResponse mockConfirmDepositSepayPayment(UUID actorId, UUID requestId) {
    requireMockPaymentEnabled();
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }
    if (request.isDepositPaid()) {
      return toResponse(request);
    }
    if (!request.hasSignedContract()
        || !"SEPAY".equalsIgnoreCase(request.getDepositMethod())
        || request.getDepositOrderCode() == null) {
      throw failure(
          HttpStatus.CONFLICT, "PAYMENT_NOT_PAYABLE", "Contract is not awaiting a Sepay deposit");
    }
    String paymentRef = "SEPAY-" + request.getDepositOrderCode();
    request.confirmOnlineDeposit(paymentRef, request.getDepositAmount(), "SEPAY");
    requests.saveAndFlush(request);
    allocateDepositAcrossOccurrences(request);
    publishContractDepositSettled(request);
    return toResponse(request);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean isPaymentDue(UUID inspectionId) {
    if (inspectionId == null) {
      return false;
    }
    return occurrences
        .findByInspectionId(inspectionId)
        .map(occurrence -> occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAID)
        .orElse(false);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean isAcceptedOrPaid(UUID inspectionId) {
    if (inspectionId == null) {
      return false;
    }
    return occurrences
        .findByInspectionId(inspectionId)
        .map(
            occurrence ->
                occurrence.getReportAcceptedAt() != null
                    || occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID)
        .orElse(false);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean requiresPayoutBeforePublish(UUID inspectionId) {
    // The report is published before Customer settlement and Inspector payout.
    return false;
  }

  @Override
  @Transactional
  public void onReportApproved(UUID inspectionId) {
    // Payout becomes ELIGIBLE only after Customer settles the outstanding balance.
  }

  @Override
  @Transactional
  public void onReportPublished(UUID inspectionId) {
    // Payout becomes ELIGIBLE only after Customer settles the outstanding balance.
  }

  @Override
  @Transactional
  public void acceptReport(UUID actorId, UUID inspectionId, UUID reportVersionId) {
    if (actorId == null || inspectionId == null || reportVersionId == null) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "ARGUMENT_INVALID",
          "Actor, inspection and version IDs are required");
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockByInspectionId(inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "OCCURRENCE_NOT_FOUND",
                        "No contract occurrence linked to inspection"));
    ServiceRequest request =
        requests
            .findById(occurrence.getRequestId())
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
    customerAcceptReport(actorId, request.getId(), occurrence.getId(), reportVersionId);
  }

  @Override
  @Transactional
  public InspectionReportAcceptancePort.SepayCheckoutDetails createSepayPaymentLink(
      UUID actorId, UUID inspectionId) {
    if (actorId == null || inspectionId == null) {
      throw failure(
          HttpStatus.BAD_REQUEST, "ARGUMENT_INVALID", "Actor and inspection IDs are required");
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockByInspectionId(inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "OCCURRENCE_NOT_FOUND",
                        "No contract occurrence linked to inspection"));
    ServiceRequest request =
        requests
            .findById(occurrence.getRequestId())
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));

    SepayPaymentLinkResponse resp =
        createSepayPaymentLink(actorId, request.getId(), occurrence.getId());
    return new InspectionReportAcceptancePort.SepayCheckoutDetails(
        resp.orderCode(), resp.amount(), resp.paymentLinkId(), resp.checkoutUrl(), resp.qrCode());
  }

  @Override
  @Transactional
  public void mockConfirmSepayPayment(UUID actorId, UUID inspectionId) {
    requireMockPaymentEnabled();
    if (actorId == null || inspectionId == null) {
      throw failure(
          HttpStatus.BAD_REQUEST, "ARGUMENT_INVALID", "Actor and inspection IDs are required");
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockByInspectionId(inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "OCCURRENCE_NOT_FOUND",
                        "No contract occurrence linked to inspection"));
    ServiceRequest request =
        requests
            .findById(occurrence.getRequestId())
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));

    UserAccess.ActiveUser actor = requireActor(actorId, null);
    requireRequestForActor(actor, request.getId());
    if (actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    } else if (!actor.hasRole(Roles.CUSTOMER)
        || actor.ownerCustomerId() == null
        || !actor.ownerCustomerId().equals(request.getOwnerCustomerId())) {
      throw forbidden();
    }

    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID) {
      return;
    }
    if (occurrence.getReportAcceptedAt() == null
        || occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE
        || !"SEPAY".equalsIgnoreCase(occurrence.getPaymentMethod())
        || occurrence.getGatewayOrderCode() == null) {
      throw failure(
          HttpStatus.CONFLICT, "PAYMENT_NOT_PAYABLE", "Occurrence is not awaiting a Sepay payment");
    }
    java.math.BigDecimal expectedDue = occurrence.getRemainingBalanceDue();
    if (expectedDue == null || expectedDue.compareTo(java.math.BigDecimal.ZERO) <= 0) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYMENT_AMOUNT_INVALID",
          "Occurrence remaining balance must be positive");
    }

    String paymentRef = "SEPAY-" + occurrence.getGatewayOrderCode();
    occurrence.confirmOnlinePayment(paymentRef, expectedDue, "SEPAY");
    markPayoutEligibleAfterCustomerPayment(occurrence);
    occurrences.saveAndFlush(occurrence);
    publishPaymentSettled(occurrence);
  }

  /** Manager creates a Sepay VietQR payout code targeting the assigned Inspector's bank account. */
  @Transactional
  public SepayPaymentLinkResponse createSepayPayoutLink(
      UUID actorId, UUID requestId, UUID occurrenceId) {
    UserAccess.ActiveUser manager = requireActor(actorId, Mf2ActorPolicy.ActorKind.MANAGER);
    requireRequestForManagerLocked(manager, requestId);
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockById(occurrenceId)
            .filter(value -> requestId.equals(value.getRequestId()))
            .orElseThrow(
                () ->
                    failure(HttpStatus.NOT_FOUND, "OCCURRENCE_NOT_FOUND", "Occurrence not found"));
    if (occurrence.getPayout() == null) {
      throw failure(
          HttpStatus.CONFLICT, "INSPECTOR_PAYOUT_UNAVAILABLE", "Inspector payout is not available");
    }
    if ("FULL".equals(occurrence.getRefundStatus())
        && occurrence.getInspectorPayoutTransferDue().signum() <= 0) {
      throw failure(HttpStatus.CONFLICT, "PAYOUT_NOT_DUE", "No remaining Inspector payment");
    }
    if (occurrence.getPayoutStatus() == ServiceRequestOccurrence.OccurrencePayoutStatus.PAID
        && occurrence.getPayoutAdvanceAmount().signum() > 0) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYOUT_ALREADY_SETTLED",
          "Inspector payout has already been completed");
    }
    if (occurrence.getPayoutStatus() == ServiceRequestOccurrence.OccurrencePayoutStatus.PAID) {
      long existingCode =
          occurrence.getPayoutOrderCode() != null ? occurrence.getPayoutOrderCode() : 0L;
      long paidAmount =
          occurrence.getRemainingInspectorNetPayout() != null
                  && occurrence
                          .getRemainingInspectorNetPayout()
                          .compareTo(java.math.BigDecimal.ZERO)
                      > 0
              ? toPayoutAmountVnd(occurrence.getRemainingInspectorNetPayout())
              : 0L;
      return new SepayPaymentLinkResponse(
          existingCode, null, "SDIPAY" + existingCode, paidAmount, String.valueOf(existingCode));
    }
    boolean overdueAdvance =
        occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAYMENT_DUE
            && paymentPolicy.get().allowsAdvance(occurrence, DemoClock.now());
    if (occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAID && !overdueAdvance) {
      throw failure(
          HttpStatus.CONFLICT, "CUSTOMER_PAYMENT_REQUIRED", CUSTOMER_PAYMENT_REQUIRED_DETAIL);
    }
    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID
        && occurrence.getPayoutStatus()
            == ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING) {
      occurrence.markPayoutEligible();
    }
    if (occurrence.getInspectorId() == null) {
      throw failure(
          HttpStatus.CONFLICT, "INSPECTOR_NOT_ASSIGNED", "No inspector assigned to receive payout");
    }
    UserAccess.PayoutBankDetails bankDetails =
        users.findInspectorPayoutBankDetails(occurrence.getInspectorId()).orElse(null);
    if (bankDetails == null || !bankDetails.isComplete()) {
      throw failure(
          HttpStatus.CONFLICT,
          "INSPECTOR_PAYOUT_BANK_INFO_REQUIRED",
          "Inspector must enter payout bank account details before Manager can settle payout");
    }
    if (occurrence.getCurrency() != null && !"VND".equalsIgnoreCase(occurrence.getCurrency())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "CURRENCY_UNSUPPORTED",
          "Sepay online payout is only supported for VND contracts. Currency is "
              + occurrence.getCurrency());
    }
    long amount = toPayoutAmountVnd(occurrence.getInspectorPayoutTransferDue());
    long payoutOrderCode =
        occurrence.getPayoutOrderCode() != null && occurrence.getPayoutOrderCode() > 0
            ? occurrence.getPayoutOrderCode()
            : generateUniquePayoutOrderCode();

    SepayGateway.SepayPaymentLink link =
        sepayGateway.createPayoutLink(
            payoutOrderCode,
            amount,
            bankDetails.accountNumber(),
            bankDetails.bankName(),
            bankDetails.accountHolder());

    occurrence
        .getPayout()
        .snapshotRecipient(
            bankDetails.bankName(),
            bankDetails.accountNumber(),
            bankDetails.accountHolder(),
            "SEPAY");
    occurrence.assignSepayPayoutOrder(payoutOrderCode);
    occurrences.saveAndFlush(occurrence);
    return new SepayPaymentLinkResponse(
        payoutOrderCode, link.checkoutUrl(), link.qrCode(), amount, link.paymentLinkId());
  }

  @Override
  @Transactional
  public InspectionReportAcceptancePort.SepayCheckoutDetails createSepayPayoutLink(
      UUID actorId, UUID inspectionId) {
    if (actorId == null || inspectionId == null) {
      throw failure(
          HttpStatus.BAD_REQUEST, "ARGUMENT_INVALID", "Actor and inspection IDs are required");
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockByInspectionId(inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "OCCURRENCE_NOT_FOUND",
                        "No contract occurrence linked to inspection"));
    SepayPaymentLinkResponse resp =
        createSepayPayoutLink(actorId, occurrence.getRequestId(), occurrence.getId());
    return new InspectionReportAcceptancePort.SepayCheckoutDetails(
        resp.orderCode(), resp.amount(), resp.paymentLinkId(), resp.checkoutUrl(), resp.qrCode());
  }

  /** Outgoing webhook settles Inspector payout automatically when transfer matches SDIPAY<code>. */
  @Transactional
  public void applySepayWebhookPayout(long payoutOrderCode, long amount, String reference) {
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockByPayoutOrderCode(payoutOrderCode)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "OCCURRENCE_NOT_FOUND",
                        "Occurrence with payoutOrderCode " + payoutOrderCode + " not found"));

    String payoutRef =
        (reference != null && !reference.isBlank())
            ? reference.trim()
            : ("SEPAY-OUT-" + payoutOrderCode);
    java.math.BigDecimal transferAmount = java.math.BigDecimal.valueOf(amount);
    if (occurrence.getPayoutStatus() == ServiceRequestOccurrence.OccurrencePayoutStatus.PAID) {
      if (occurrence.getPayoutAdvanceAmount().signum() == 0
          || payoutRef.equals(occurrence.getPayoutReference())) {
        return;
      }
      throw failure(
          HttpStatus.CONFLICT,
          "PAYOUT_ALREADY_SETTLED",
          "Inspector payout was already completed; reconcile the incoming transfer record");
    }
    if ("FULL".equals(occurrence.getRefundStatus())
        && occurrence.getInspectorPayoutTransferDue().signum() <= 0) {
      throw failure(HttpStatus.CONFLICT, "PAYOUT_NOT_DUE", "No remaining Inspector payment");
    }
    boolean overdueAdvance =
        occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAYMENT_DUE
            && paymentPolicy.get().allowsAdvance(occurrence, DemoClock.now());
    if (occurrence.getPaymentStatus() != OccurrencePaymentStatus.PAID && !overdueAdvance) {
      throw failure(
          HttpStatus.CONFLICT, "CUSTOMER_PAYMENT_REQUIRED", CUSTOMER_PAYMENT_REQUIRED_DETAIL);
    }
    if (occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID
        && occurrence.getPayoutStatus()
            == ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING) {
      occurrence.markPayoutEligible();
    }
    if (occurrence.getInspectorId() == null) {
      throw failure(
          HttpStatus.CONFLICT, "INSPECTOR_NOT_ASSIGNED", "No inspector assigned to receive payout");
    }

    long expectedAmount = toPayoutAmountVnd(occurrence.getInspectorPayoutTransferDue());
    if (amount != expectedAmount) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "PAYOUT_AMOUNT_MISMATCH",
          "Transfer amount "
              + amount
              + " does not match expected inspector net payout "
              + expectedAmount);
    }

    UUID attributedManagerId =
        requests
            .findById(occurrence.getRequestId())
            .map(
                req ->
                    req.getAssignedManagerId() != null
                        ? req.getAssignedManagerId()
                        : req.getCreatedByUserId())
            .orElse(null);
    if (occurrences.existsOtherByPayoutReferenceIgnoreCase(occurrence.getId(), payoutRef)
        || occurrences.existsPayoutAdvanceReference(payoutRef)) {
      throw failure(
          HttpStatus.CONFLICT,
          "PAYOUT_REFERENCE_DUPLICATE",
          "External payout reference has already been used for another occurrence");
    }
    if (overdueAdvance) {
      occurrence.confirmOverdueAdvancePayout(
          payoutRef,
          "Platform advance payout via SePay for overdue Customer payment",
          attributedManagerId);
    } else {
      occurrence.confirmSepayPayout(payoutRef, attributedManagerId, transferAmount);
    }
    occurrences.saveAndFlush(occurrence);
    if (overdueAdvance && attributedManagerId != null) {
      recordFinanceAudit(
          attributedManagerId,
          "SERVICE_OCCURRENCE",
          occurrence.getId(),
          "PAYOUT_ADVANCED",
          "RECORDED",
          "amount=" + transferAmount + ",ref=" + payoutRef);
    }
    if (events != null) {
      events.publishEvent(
          new InspectorPayoutSettledEvent(
              occurrence.getId(),
              occurrence.getRequestId(),
              occurrence.getInspectionId(),
              occurrence.getInspectorId(),
              attributedManagerId,
              payoutRef,
              transferAmount,
              "SEPAY",
              true,
              DemoClock.now(),
              overdueAdvance));
    }
  }

  @Override
  @Transactional
  public InspectionReportAcceptancePort.VnPayCheckoutDetails createVnPayPaymentLink(
      UUID actorId, UUID inspectionId, String clientIp) {
    return createVnPayPaymentLink(actorId, inspectionId, clientIp, false);
  }

  @Override
  @Transactional
  public InspectionReportAcceptancePort.VnPayCheckoutDetails createVnPayPaymentLink(
      UUID actorId, UUID inspectionId, String clientIp, boolean mobileClient) {
    if (actorId == null || inspectionId == null) {
      throw failure(
          HttpStatus.BAD_REQUEST, "ARGUMENT_INVALID", "Actor and inspection IDs are required");
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockByInspectionId(inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "OCCURRENCE_NOT_FOUND",
                        "No contract occurrence linked to inspection"));
    ServiceRequest request =
        requests
            .findById(occurrence.getRequestId())
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));

    VnPayPaymentLinkResponse resp =
        createVnPayPaymentLink(
            actorId, request.getId(), occurrence.getId(), clientIp, mobileClient);
    return new InspectionReportAcceptancePort.VnPayCheckoutDetails(
        resp.orderCode(), resp.amount(), resp.txnRef(), resp.checkoutUrl());
  }

  @Override
  @Transactional
  public void cancelUnpaidPaymentOrder(UUID actorId, UUID inspectionId) {
    if (actorId == null || inspectionId == null) {
      throw failure(
          HttpStatus.BAD_REQUEST, "ARGUMENT_INVALID", "Actor and inspection IDs are required");
    }
    ServiceRequestOccurrence occurrence =
        occurrences
            .findWithLockByInspectionId(inspectionId)
            .orElseThrow(
                () ->
                    failure(
                        HttpStatus.NOT_FOUND,
                        "OCCURRENCE_NOT_FOUND",
                        "No contract occurrence linked to inspection"));
    cancelUnpaidPaymentOrder(actorId, occurrence.getRequestId(), occurrence.getId());
  }

  @Override
  @Transactional(readOnly = true)
  public InspectionReportAcceptancePort.PaymentDocumentInfo paymentDocumentInfo(
      UUID actorId, UUID inspectionId) {
    var occurrence =
        occurrences
            .findByInspectionId(inspectionId)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Payment not found"));
    requireScopedFinancialRequest(actorId, occurrence.getRequestId());
    String refundReferences =
        occurrence.getRefunds().stream()
            .filter(r -> r.getStatus() == ServiceRefund.RefundStatus.COMPLETED)
            .map(ServiceRefund::getReference)
            .filter(java.util.Objects::nonNull)
            .collect(java.util.stream.Collectors.joining(", "));
    return new InspectionReportAcceptancePort.PaymentDocumentInfo(
        occurrence.getPaymentReference(), occurrence.getRefundedAmount(), refundReferences);
  }

  @Override
  @Transactional(readOnly = true)
  public InspectionReportAcceptancePort.PaymentStatusDetails getPaymentStatus(
      UUID actorId, UUID inspectionId) {
    if (inspectionId == null) {
      return new InspectionReportAcceptancePort.PaymentStatusDetails(
          false, false, "NOT_APPLICABLE", null, null, null);
    }
    ServiceRequestOccurrence occurrence = occurrences.findByInspectionId(inspectionId).orElse(null);
    if (occurrence == null) {
      return new InspectionReportAcceptancePort.PaymentStatusDetails(
          false, false, "NOT_APPLICABLE", null, null, null);
    }
    boolean accepted = occurrence.getReportAcceptedAt() != null;
    boolean isPaid = occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID;
    String status = occurrence.getPaymentStatus().name();
    Long orderCode = occurrence.getGatewayOrderCode();
    Long amount =
        occurrence.getTotalPrice() != null ? occurrence.getTotalPrice().longValue() : null;
    String checkoutUrl = null;
    if (!isPaid
        && orderCode != null
        && orderCode > 0
        && "SEPAY".equalsIgnoreCase(occurrence.getPaymentMethod())) {
      try {
        checkoutUrl =
            sepayGateway
                .createPaymentLink(
                    orderCode,
                    toGatewayAmountVnd(occurrence.getRemainingBalanceDue()),
                    "SDI OCC " + occurrence.getOccurrenceIndex(),
                    null,
                    null,
                    null)
                .checkoutUrl();
      } catch (BusinessException ex) {
        if (!"PAYMENT_GATEWAY_DISABLED".equals(ex.code())) {
          throw ex;
        }
      }
    }
    boolean includeInternalFinance = true;
    UserAccess.PayoutBankDetails bankDetails = null;
    if (actorId != null) {
      boolean isStaffOrInspector =
          users
              .findUser(actorId)
              .map(
                  actor ->
                      actor.hasRole(Roles.MANAGER)
                          || actor.hasRole(Roles.ADMIN)
                          || actor.hasRole(Roles.INSPECTOR))
              .orElse(false);
      includeInternalFinance = isStaffOrInspector;
      if (isStaffOrInspector && occurrence.getInspectorId() != null) {
        bankDetails =
            users.findInspectorPayoutBankDetails(occurrence.getInspectorId()).orElse(null);
      }
    }
    ServiceRequest req =
        occurrence.getRequestId() != null
            ? requests.findById(occurrence.getRequestId()).orElse(null)
            : null;
    return toPaymentStatusDetails(
        occurrence, checkoutUrl, req, bankDetails, includeInternalFinance);
  }

  @Override
  @Transactional(readOnly = true)
  public java.util.Map<UUID, InspectionReportAcceptancePort.PaymentStatusDetails>
      getPaymentStatuses(java.util.Collection<UUID> inspectionIds) {
    if (inspectionIds == null || inspectionIds.isEmpty()) {
      return java.util.Map.of();
    }
    List<ServiceRequestOccurrence> matched = occurrences.findByInspectionIdIn(inspectionIds);
    List<UUID> requestIds =
        matched.stream()
            .map(ServiceRequestOccurrence::getRequestId)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    java.util.Map<UUID, ServiceRequest> requestMap = new java.util.HashMap<>();
    for (ServiceRequest req : requests.findAllById(requestIds)) {
      requestMap.put(req.getId(), req);
    }
    java.util.Map<UUID, InspectionReportAcceptancePort.PaymentStatusDetails> byInspection =
        new java.util.HashMap<>();
    for (ServiceRequestOccurrence occurrence : matched) {
      if (occurrence.getInspectionId() == null) {
        continue;
      }
      ServiceRequest req = requestMap.get(occurrence.getRequestId());
      byInspection.put(occurrence.getInspectionId(), toPaymentStatusDetails(occurrence, null, req));
    }
    return byInspection;
  }

  private InspectionReportAcceptancePort.PaymentStatusDetails toPaymentStatusDetails(
      ServiceRequestOccurrence occurrence, String checkoutUrl) {
    ServiceRequest req =
        occurrence.getRequestId() != null
            ? requests.findById(occurrence.getRequestId()).orElse(null)
            : null;
    return toPaymentStatusDetails(occurrence, checkoutUrl, req);
  }

  private InspectionReportAcceptancePort.PaymentStatusDetails toPaymentStatusDetails(
      ServiceRequestOccurrence occurrence, String checkoutUrl, ServiceRequest request) {
    return toPaymentStatusDetails(occurrence, checkoutUrl, request, null, true);
  }

  private InspectionReportAcceptancePort.PaymentStatusDetails toPaymentStatusDetails(
      ServiceRequestOccurrence occurrence,
      String checkoutUrl,
      ServiceRequest request,
      UserAccess.PayoutBankDetails bankDetails,
      boolean includeInternalFinance) {
    String requestDescription = request != null ? request.getDescription() : null;
    boolean accepted = occurrence.getReportAcceptedAt() != null;
    boolean isPaid = occurrence.getPaymentStatus() == OccurrencePaymentStatus.PAID;
    String status = occurrence.getPaymentStatus().name();
    Long orderCode = occurrence.getGatewayOrderCode();
    Long amount =
        occurrence.getTotalPrice() != null ? occurrence.getTotalPrice().longValue() : null;

    java.math.BigDecimal commRate = occurrence.getCommissionRate();
    java.math.BigDecimal commAmount = occurrence.getCommissionAmount();
    java.math.BigDecimal netPayout = occurrence.getInspectorNetPayout();

    if (occurrence.getTotalPrice() != null
        && occurrence.getTotalPrice().signum() > 0
        && commRate == null
        && financeSettingsService != null) {
      Optional<InspectionFinanceSettings> current = financeSettingsService.findCurrentSettings();
      if (current.isPresent() && current.get().isFullyConfigured()) {
        InspectionFinanceSettings s = current.get();
        InspectionFinanceCalculator.FinanceCalculation calc =
            InspectionFinanceCalculator.calculate(
                occurrence.getTotalPrice(), s.getCommissionRate());
        commRate = calc.commissionRate();
        commAmount = calc.commissionAmount();
        netPayout = calc.inspectorNetPayout();
      }
    }

    return new InspectionReportAcceptancePort.PaymentStatusDetails(
        accepted,
        isPaid,
        status,
        orderCode,
        amount,
        checkoutUrl,
        includeInternalFinance ? commRate : null,
        includeInternalFinance ? commAmount : null,
        includeInternalFinance ? netPayout : null,
        includeInternalFinance && occurrence.getPayoutStatus() != null
            ? occurrence.getPayoutStatus().name()
            : null,
        includeInternalFinance ? occurrence.getPayoutReference() : null,
        requestDescription,
        occurrence.getPaymentMethod(),
        occurrence.getPaymentDueAt(),
        occurrence.getPaymentConfirmedAt(),
        includeInternalFinance && bankDetails != null ? bankDetails.bankName() : null,
        includeInternalFinance && bankDetails != null ? bankDetails.accountNumber() : null,
        includeInternalFinance && bankDetails != null ? bankDetails.accountHolder() : null,
        includeInternalFinance && bankDetails != null ? bankDetails.bankBranch() : null,
        includeInternalFinance && occurrence.isPayoutHeldForRefund(),
        occurrence.getDepositRate(),
        occurrence.getDepositAmount(),
        occurrence.getBalanceAmount(),
        occurrence.getDepositStatus(),
        request != null && request.getDepositConfirmedAt() != null
            ? request.getDepositConfirmedAt()
            : occurrence.getDepositPaidAt(),
        request != null ? request.getDepositOrderCode() : occurrence.getDepositOrderCode(),
        request != null ? request.getDepositMethod() : null,
        request != null ? request.getDepositReference() : null);
  }

  private void materializeOccurrences(ServiceRequest request, ServiceRequestQuote quote) {
    if (!occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId()).isEmpty()) {
      return;
    }
    if (quote == null) {
      quote = quotes.findByRequestId(request.getId()).orElse(null);
    }
    if (quote == null) {
      return;
    }

    if (request.getRequestType() == RequestType.RECURRING) {
      validateRecurringQuoteSchedule(
          request, quote.getFirstOccurrenceStartAt(), quote.getFirstOccurrenceEndAt());
    }
    validatePartnerEligibilityForQuote(request, quote);

    int count = request.getRequestType() == RequestType.ONE_TIME ? 1 : 0;
    if (request.getRequestType() == RequestType.RECURRING && request.getOccurrenceCount() != null) {
      count = request.getOccurrenceCount();
    } else if (request.getRequestType() == RequestType.RECURRING) {
      count = estimateOccurrenceCount(request, quote);
    }
    ZoneId zone = ZoneId.of(request.getTimezone());
    LocalDate firstDate = quote.getFirstOccurrenceStartAt().atZone(zone).toLocalDate();
    LocalTime firstTime = quote.getFirstOccurrenceStartAt().atZone(zone).toLocalTime();
    Duration duration =
        Duration.between(quote.getFirstOccurrenceStartAt(), quote.getFirstOccurrenceEndAt());

    Optional<InspectionFinanceSettings> currentSettings =
        financeSettingsService != null
            ? financeSettingsService.findCurrentSettings()
            : Optional.empty();

    List<UUID> buildingIds = resolveRequestAssetIds(request);
    if (buildingIds.isEmpty()) {
      buildingIds = java.util.Collections.singletonList(request.getAssetId());
    }
    List<ServiceRequestQuoteItem> quoteLineItems =
        quoteItems != null && quoteItems.isPresent() && quote.getId() != null
            ? quoteItems.get().findByQuoteIdOrderBySortOrderAsc(quote.getId())
            : List.of();
    PerAssetQuotePricing.AllocationSummary pricingSummary =
        PerAssetQuotePricing.summarizeItems(
            buildingIds, quoteLineItems, Map.of(), quote.getEffectivePrice());
    int sequenceIndex = 1;
    for (int index = 0; index < count; index++) {
      LocalDate date = index == 0 ? firstDate : recurrenceDate(request, firstDate, index);
      // An end-date recurring term stays on the customer-selected end date. A one-time quote may
      // move later and a count-based term shifts with its first date, so only the end-date case is
      // bounded by the original requested window.
      boolean boundedByCustomerEndDate =
          request.getRequestType() == RequestType.RECURRING && request.getOccurrenceCount() == null;
      if (boundedByCustomerEndDate
          && (date.isAfter(request.getRequestedUntil())
              || (request.getRecurrenceEndDate() != null
                  && date.isAfter(request.getRecurrenceEndDate())))) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "Occurrence falls outside the requested recurrence range");
      }
      Instant start =
          index == 0
              ? quote.getFirstOccurrenceStartAt()
              : date.atTime(firstTime).atZone(zone).toInstant();
      Instant end = start.plus(duration);
      LocalDate endDate = end.minusNanos(1).atZone(zone).toLocalDate();
      if (boundedByCustomerEndDate
          && (endDate.isAfter(request.getRequestedUntil())
              || (request.getRecurrenceEndDate() != null
                  && endDate.isAfter(request.getRecurrenceEndDate())))) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "Occurrence falls outside the requested recurrence range");
      }
      LocalTime localStart = start.atZone(zone).toLocalTime();
      LocalTime localEnd = end.atZone(zone).toLocalTime();
      if (date.isBefore(request.getRequestedFrom())
          || localStart.isBefore(request.getWindowStart())
          || localStart.isAfter(request.getWindowEnd())
          || localEnd.isBefore(request.getWindowStart())
          || localEnd.isAfter(request.getWindowEnd())) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "Occurrence falls outside the requested date or daily time window");
      }
      for (UUID buildingId : buildingIds) {
        ServiceRequestOccurrence occurrence =
            new ServiceRequestOccurrence(request.getId(), sequenceIndex++, start, end);
        occurrence.setAssetId(buildingId);

        BigDecimal occurrencePrice =
            pricingSummary.perAssetTotals().getOrDefault(buildingId, quote.getEffectivePrice());
        if (occurrencePrice != null) {
          if (currentSettings.isPresent() && currentSettings.get().isFullyConfigured()) {
            InspectionFinanceSettings s = currentSettings.get();
            occurrence.snapshotFinance(occurrencePrice, s.getCommissionRate());
          } else {
            occurrence.snapshotFinance(occurrencePrice, null);
          }
        }
        occurrences.save(occurrence);
      }
    }
    occurrences.flush();
  }

  private BigDecimal resolveOccurrencePrice(
      ServiceRequest request, ServiceRequestQuote quote, UUID buildingId) {
    if (quote == null) {
      return null;
    }
    List<UUID> buildingIds = resolveRequestAssetIds(request);
    if (buildingIds.isEmpty() && request.getAssetId() != null) {
      buildingIds = List.of(request.getAssetId());
    }
    List<ServiceRequestQuoteItem> quoteLineItems =
        quoteItems != null && quoteItems.isPresent() && quote.getId() != null
            ? quoteItems.get().findByQuoteIdOrderBySortOrderAsc(quote.getId())
            : List.of();
    PerAssetQuotePricing.AllocationSummary pricingSummary =
        PerAssetQuotePricing.summarizeItems(
            buildingIds, quoteLineItems, Map.of(), quote.getEffectivePrice());
    if (buildingId != null && pricingSummary.perAssetTotals().containsKey(buildingId)) {
      return pricingSummary.perAssetTotals().get(buildingId);
    }
    return quote.getEffectivePrice();
  }

  private List<String> resolveOccurrenceInspectionItems(
      ServiceRequest request, UUID dispatchAssetId) {
    if (dispatchAssetId != null
        && request != null
        && request.getId() != null
        && quoteItems != null
        && quoteItems.isPresent()) {
      ServiceRequestQuote quote = quotes.findByRequestId(request.getId()).orElse(null);
      if (quote != null && quote.getId() != null) {
        List<String> perAssetItems =
            quoteItems.get().findByQuoteIdOrderBySortOrderAsc(quote.getId()).stream()
                .filter(item -> dispatchAssetId.equals(item.getAssetId()))
                .map(item -> item.getItemLabel().trim())
                .filter(label -> !label.isEmpty())
                .distinct()
                .toList();
        if (!perAssetItems.isEmpty()) {
          return perAssetItems;
        }
      }
    }
    return request.getInspectionItems();
  }

  private List<InspectionItemRequirement> resolveItemRequirements(
      ServiceRequestQuote quote, UUID assetId, List<String> labels) {
    if (quoteItems.isEmpty() || quote.getId() == null || labels.isEmpty()) {
      return List.of();
    }
    List<ServiceRequestQuoteItem> rows =
        quoteItems.get().findByQuoteIdOrderBySortOrderAsc(quote.getId());
    boolean perAsset = rows.stream().anyMatch(row -> row.getAssetId() != null);
    return labels.stream()
        .map(
            label -> {
              var matching =
                  rows.stream()
                      .filter(
                          row ->
                              perAsset
                                  ? assetId.equals(row.getAssetId())
                                  : row.getAssetId() == null)
                      .filter(row -> label.equalsIgnoreCase(row.getItemLabel()))
                      .toList();
              int photos =
                  matching.stream().mapToInt(ServiceRequestQuoteItem::getMinPhotos).max().orElse(0);
              int videos =
                  matching.stream().mapToInt(ServiceRequestQuoteItem::getMinVideos).max().orElse(0);
              return new InspectionItemRequirement(label, photos, videos);
            })
        .toList();
  }

  private void syncQuoteLineItems(
      ServiceRequestQuote quote, List<IssueServiceQuoteRequest.QuoteLineItemInput> lineItemInputs) {
    if (quoteItems == null || quoteItems.isEmpty() || quote == null || quote.getId() == null) {
      return;
    }
    ServiceRequestQuoteItemRepository itemRepo = quoteItems.get();
    itemRepo.deleteByQuoteId(quote.getId());
    itemRepo.flush();
    if (lineItemInputs == null || lineItemInputs.isEmpty()) {
      return;
    }
    List<ServiceRequestQuoteItem> rows = new java.util.ArrayList<>(lineItemInputs.size());
    for (int i = 0; i < lineItemInputs.size(); i++) {
      IssueServiceQuoteRequest.QuoteLineItemInput item = lineItemInputs.get(i);
      rows.add(
          new ServiceRequestQuoteItem(
              quote.getId(),
              item.assetId(),
              item.itemLabel(),
              item.unitPriceVnd(),
              item.resolvedQuantity(),
              i,
              item.resolvedMinPhotos(),
              item.resolvedMinVideos()));
    }
    itemRepo.saveAll(rows);
    itemRepo.flush();
  }

  private List<UUID> resolveRequestAssetIds(ServiceRequest request) {
    if (request == null) {
      return List.of();
    }
    if (requestAssets != null && requestAssets.isPresent() && request.getId() != null) {
      List<ServiceRequestAsset> links =
          requestAssets.get().findByRequestIdOrderBySortOrderAsc(request.getId());
      if (links != null && !links.isEmpty()) {
        return links.stream().map(ServiceRequestAsset::getAssetId).distinct().toList();
      }
    }
    return request.getAssetId() != null ? List.of(request.getAssetId()) : List.of();
  }

  private void validateRecurringQuoteSchedule(
      ServiceRequest request, Instant firstStartAt, Instant firstEndAt) {
    ZoneId zone = ZoneId.of(request.getTimezone());
    LocalDate firstDate = firstStartAt.atZone(zone).toLocalDate();
    LocalDate firstEndDate =
        firstEndAt != null ? firstEndAt.minusNanos(1).atZone(zone).toLocalDate() : firstDate;
    long spanDays = Math.max(0L, ChronoUnit.DAYS.between(firstDate, firstEndDate));
    if (firstDate.isBefore(request.getRequestedFrom())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "RECURRENCE_INVALID",
          "The first quoted occurrence cannot be earlier than the requested start date");
    }
    LocalDate occurrenceEnd;
    if (request.getOccurrenceCount() != null) {
      // The customer bought a fixed number of visits. Moving the first date shifts the whole term.
      occurrenceEnd =
          recurrenceDate(request, firstDate, request.getOccurrenceCount() - 1).plusDays(spanDays);
    } else {
      // The customer chose an end date. It stays fixed; a later start must still fit two visits.
      occurrenceEnd = request.getRecurrenceEndDate();
      if (occurrenceEnd == null || occurrenceEnd.isAfter(request.getRequestedUntil())) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "The recurring schedule contract term has changed; create a new request with a valid end date");
      }
      if (firstEndDate.isAfter(occurrenceEnd)) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "The first quoted occurrence must be on or before the customer-selected end date");
      }
    }
    int count = 0;
    for (int index = 0; index <= 100; index++) {
      LocalDate date = recurrenceDate(request, firstDate, index);
      if (date.plusDays(spanDays).isAfter(occurrenceEnd)) break;
      count++;
    }
    if (count < 2) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "RECURRENCE_INVALID",
          "The revised schedule must keep at least two inspection occurrences");
    }
    if (count > 100) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "RECURRENCE_INVALID",
          "The recurring request cannot contain more than 100 inspection occurrences");
    }
  }

  private void validatePartnerEligibilityForQuote(
      ServiceRequest request, ServiceRequestQuote quote) {
    // Quotes no longer carry a partner pair; eligibility for a concrete Inspector/drone is now
    // enforced by assignOccurrence and by the platform inspection assignment port.
    UUID inspectorId = quote.getInspectorId();
    UUID droneId = quote.getDroneId();
    if (inspectorId == null || droneId == null) {
      return;
    }
    List<Instant> starts = proposedOccurrenceStarts(request, quote.getFirstOccurrenceStartAt());
    if (!partners.isEligibleInspectorForAllDates(inspectorId, starts)) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "INVALID_PARTNER_INSPECTOR",
          "The selected Inspector's pilot license must remain valid for every scheduled occurrence");
    }
    if (!partners.isEligibleDroneForAllDates(droneId, inspectorId, starts)) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "INVALID_PARTNER_DRONE",
          "The selected drone and Inspector must remain eligible for every scheduled occurrence");
    }
  }

  private List<Instant> proposedOccurrenceStarts(ServiceRequest request, Instant quotedStart) {
    if (request.getRequestType() == RequestType.ONE_TIME) {
      return List.of(quotedStart);
    }

    ZoneId zone = ZoneId.of(request.getTimezone());
    LocalDate firstDate = quotedStart.atZone(zone).toLocalDate();
    LocalTime firstTime = quotedStart.atZone(zone).toLocalTime();
    LocalDate lastDate;
    if (request.getOccurrenceCount() != null) {
      // A count-based term shifts with the proposed first date.
      lastDate = recurrenceDate(request, firstDate, request.getOccurrenceCount() - 1);
    } else {
      // An end-date term stays fixed on the customer-selected end date.
      lastDate = request.getRecurrenceEndDate();
      if (lastDate == null || lastDate.isAfter(request.getRequestedUntil())) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "The recurring schedule contract term has changed; create a new request with a valid end date");
      }
      if (firstDate.isAfter(lastDate)) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "RECURRENCE_INVALID",
            "The first quoted occurrence must be on or before the customer-selected end date");
      }
    }

    List<Instant> starts = new java.util.ArrayList<>();
    for (int index = 0; index < 100; index++) {
      LocalDate date = recurrenceDate(request, firstDate, index);
      if (date.isAfter(lastDate)) {
        break;
      }
      starts.add(date.atTime(firstTime).atZone(zone).toInstant());
    }
    if (starts.isEmpty() || starts.size() > 100) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "RECURRENCE_INVALID",
          "The recurring request must contain between 2 and 100 inspection occurrences");
    }
    return List.copyOf(starts);
  }

  private int estimateOccurrenceCount(ServiceRequest request, ServiceRequestQuote quote) {
    ZoneId zone = ZoneId.of(request.getTimezone());
    LocalDate firstDate = quote.getFirstOccurrenceStartAt().atZone(zone).toLocalDate();
    LocalDate firstEndDate =
        quote.getFirstOccurrenceEndAt() != null
            ? quote.getFirstOccurrenceEndAt().minusNanos(1).atZone(zone).toLocalDate()
            : firstDate;
    long spanDays = Math.max(0L, ChronoUnit.DAYS.between(firstDate, firstEndDate));
    LocalDate lastDate =
        request.getRecurrenceEndDate().isBefore(request.getRequestedUntil())
            ? request.getRecurrenceEndDate()
            : request.getRequestedUntil();
    int count = 0;
    LocalDate date = firstDate;
    while (!date.plusDays(spanDays).isAfter(lastDate) && count < 100) {
      count++;
      date = recurrenceDate(request, firstDate, count);
    }
    if (count < 1) {
      throw failure(
          HttpStatus.BAD_REQUEST, "RECURRENCE_INVALID", "Recurring range contains no occurrences");
    }
    return count;
  }

  private LocalDate recurrenceDate(
      ServiceRequest request, LocalDate firstDate, int occurrenceIndex) {
    return recurrenceDate(
        request.getRecurrenceUnit(), request.getRecurrenceInterval(), firstDate, occurrenceIndex);
  }

  private LocalDate recurrenceDate(
      String unit, Integer interval, LocalDate firstDate, int occurrenceIndex) {
    if (unit == null || interval == null || firstDate == null || occurrenceIndex < 0) {
      throw failure(HttpStatus.BAD_REQUEST, "RECURRENCE_INVALID", "Recurrence cadence is invalid");
    }
    int offset = Math.multiplyExact(occurrenceIndex, interval);
    return switch (unit) {
      case "DAY" -> firstDate.plusDays(offset);
      case "WEEK" -> firstDate.plusWeeks(offset);
      case "MONTH" -> firstDate.plusMonths(offset);
      default ->
          throw failure(
              HttpStatus.BAD_REQUEST, "RECURRENCE_INVALID", "Recurrence cadence is invalid");
    };
  }

  private static List<String> stringList(Object value) {
    if (!(value instanceof List<?> values)) return List.of();
    return values.stream().filter(String.class::isInstance).map(String.class::cast).toList();
  }

  private void requireCandidateEligible(
      PartnerCandidateEvaluation.Result candidate, HttpStatus failureStatus) {
    if (candidate == null) {
      throw failure(
          failureStatus,
          "PARTNER_PAIR_NEEDS_VERIFICATION",
          "Partner eligibility and required capabilities could not be evaluated");
    }
    if (candidate.capabilityFit() == PartnerCandidateEvaluation.Status.MISMATCH) {
      throw failure(
          failureStatus,
          "PARTNER_CAPABILITY_MISMATCH",
          "Drone does not declare all required capabilities");
    }
    if (candidate.capabilityFit() == PartnerCandidateEvaluation.Status.UNKNOWN) {
      throw failure(
          failureStatus,
          "PARTNER_CAPABILITY_UNKNOWN",
          "Required capabilities or altitude cannot be verified for this drone");
    }
    if (candidate.eligibility() != PartnerCandidateEvaluation.Status.PASS) {
      throw failure(
          failureStatus,
          "PARTNER_PAIR_INELIGIBLE",
          "Selected partner pair fails eligibility checks");
    }
  }

  /**
   * The Manager may move the first inspection later than the customer's requested date and span
   * multiple work days. The quote still has to use the customer's daily time window, and an
   * end-date recurring quote may not run past the customer-selected end date.
   */
  private void requireQuoteFirstOccurrenceWindow(
      ServiceRequest request, Instant start, Instant end) {
    if (start == null || end == null || !end.isAfter(start)) {
      throw failure(HttpStatus.BAD_REQUEST, "INVALID_DATES", "Occurrence end must be after start");
    }
    ZoneId zone = ZoneId.of(request.getTimezone());
    LocalDate date = start.atZone(zone).toLocalDate();
    LocalDate endDate = end.minusNanos(1).atZone(zone).toLocalDate();
    if (date.isBefore(request.getRequestedFrom())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "OUTSIDE_REQUESTED_WINDOW",
          "The first occurrence cannot be earlier than the customer-requested date");
    }
    if (request.getRequestType() == RequestType.RECURRING) {
      LocalTime firstTime = start.atZone(zone).toLocalTime();
      Instant nextStart =
          recurrenceDate(request, date, 1).atTime(firstTime).atZone(zone).toInstant();
      if (end.isAfter(nextStart)) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "OUTSIDE_REQUESTED_WINDOW",
            "An occurrence cannot extend past the start of the next recurring occurrence");
      }
      if (request.getOccurrenceCount() == null
          && (request.getRecurrenceEndDate() == null
              || endDate.isAfter(request.getRecurrenceEndDate()))) {
        throw failure(
            HttpStatus.BAD_REQUEST,
            "OUTSIDE_REQUESTED_WINDOW",
            "The first occurrence must be on or before the customer-selected end date");
      }
    }
    requireDailyTimeWindow(request, start, end, zone);
  }

  /**
   * Dispatch may adjust the time inside an accepted occurrence but not move it outside the term the
   * Customer accepted. A count-based recurring term shifts with the quoted first date.
   */
  private void requireQuotedOccurrenceWindow(
      ServiceRequest request,
      Instant acceptedFirstStartAt,
      Instant acceptedFirstEndAt,
      Instant start,
      Instant end) {
    if (start == null || end == null || !end.isAfter(start)) {
      throw failure(HttpStatus.BAD_REQUEST, "INVALID_DATES", "Occurrence end must be after start");
    }
    ZoneId zone = ZoneId.of(request.getTimezone());
    LocalDate date = start.atZone(zone).toLocalDate();
    LocalDate endDate = end.minusNanos(1).atZone(zone).toLocalDate();
    LocalDate firstDate = acceptedFirstStartAt.atZone(zone).toLocalDate();
    LocalDate acceptedEndDate =
        acceptedFirstEndAt != null
            ? acceptedFirstEndAt.minusNanos(1).atZone(zone).toLocalDate()
            : firstDate;
    long spanDays = Math.max(0L, ChronoUnit.DAYS.between(firstDate, acceptedEndDate));
    LocalDate lastDate;
    if (request.getRequestType() == RequestType.ONE_TIME) {
      lastDate = acceptedEndDate;
    } else if (request.getOccurrenceCount() != null) {
      lastDate =
          recurrenceDate(request, firstDate, request.getOccurrenceCount() - 1).plusDays(spanDays);
    } else {
      lastDate =
          request.getRecurrenceEndDate() != null
              ? request.getRecurrenceEndDate()
              : request.getRequestedUntil();
    }
    if (date.isBefore(firstDate) || endDate.isAfter(lastDate)) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "OUTSIDE_REQUESTED_WINDOW",
          "Occurrence must stay inside the accepted quote schedule");
    }
    requireDailyTimeWindow(request, start, end, zone);
  }

  private void requireDailyTimeWindow(
      ServiceRequest request, Instant start, Instant end, ZoneId zone) {
    LocalTime localStart = start.atZone(zone).toLocalTime();
    LocalTime localEnd = end.atZone(zone).toLocalTime();
    if (localStart.isBefore(request.getWindowStart())
        || localStart.isAfter(request.getWindowEnd())
        || localEnd.isBefore(request.getWindowStart())
        || localEnd.isAfter(request.getWindowEnd())) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          "OUTSIDE_REQUESTED_WINDOW",
          "Occurrence must fit the requested daily time window");
    }
  }

  private byte[] validateAndExtractFile(MultipartFile file) {
    return validateUploadedDocument(
        file,
        ALLOWED_CONTRACT_TYPES,
        "CONTRACT_FILE_INVALID",
        "CONTRACT_TOO_LARGE",
        "Signed contract",
        "Only PDF, DOCX, JPEG, and PNG files are allowed");
  }

  private byte[] validateUploadedDocument(
      MultipartFile file,
      Set<String> allowedTypes,
      String invalidCode,
      String tooLargeCode,
      String label,
      String typeErrorMessage) {
    if (file == null || file.isEmpty()) {
      throw failure(HttpStatus.BAD_REQUEST, invalidCode, label + " file is required");
    }
    String contentType =
        file.getContentType() == null
            ? ""
            : file.getContentType().toLowerCase(java.util.Locale.ROOT);
    if (!allowedTypes.contains(contentType)) {
      throw failure(HttpStatus.UNSUPPORTED_MEDIA_TYPE, invalidCode, typeErrorMessage);
    }
    if (file.getSize() > MAX_CONTRACT_SIZE_BYTES) {
      throw failure(
          HttpStatus.PAYLOAD_TOO_LARGE,
          tooLargeCode,
          "Maximum " + label.toLowerCase(java.util.Locale.ROOT) + " size is 10 MB");
    }
    byte[] content;
    try {
      content = file.getBytes();
    } catch (IOException exception) {
      throw failure(HttpStatus.BAD_REQUEST, invalidCode, label + " file could not be read");
    }
    if (content.length == 0 || content.length > MAX_CONTRACT_SIZE_BYTES) {
      throw failure(HttpStatus.PAYLOAD_TOO_LARGE, invalidCode, label + " size is invalid");
    }
    if (!hasExpectedSignature(content, contentType)) {
      throw failure(
          HttpStatus.BAD_REQUEST,
          invalidCode,
          "Uploaded file content does not match its declared type");
    }
    return content;
  }

  private EvidenceObjectStore requireStore() {
    return objectStore.orElseThrow(
        () ->
            failure(
                HttpStatus.BAD_GATEWAY,
                "STORAGE_UNAVAILABLE",
                "Contract storage is not configured"));
  }

  private void recordQuoteAudit(
      UserAccess.ActiveUser manager,
      ServiceRequest request,
      ServiceRequestQuote quote,
      java.math.BigDecimal previousPrice,
      ServiceRequest.ServiceRequestStatus previousStatus) {
    if (jdbcTemplate == null) {
      return;
    }
    jdbcTemplate.update(
        """
        INSERT INTO audit_events
          (actor_user_id, action, aggregate_type, aggregate_id,
           before_status, after_status, aggregate_version, safe_metadata, created_at)
        VALUES (?, 'MF2_QUOTE_SAVED', 'SERVICE_REQUEST', ?, ?, ?, ?,
          jsonb_build_object('quoteId', ?::text,
            'firstOccurrenceStartAt', ?::text, 'firstOccurrenceEndAt', ?::text,
            'inspectorId', ?::text, 'droneId', ?::text,
            'pricePerOccurrenceVnd', ?::text, 'previousPricePerOccurrenceVnd', ?::text,
            'updatedAt', ?::text), CURRENT_TIMESTAMP)
        """,
        manager.id(),
        request.getId(),
        previousStatus.name(),
        request.getStatus().name(),
        quote.getRowVersion(),
        quote.getId().toString(),
        quote.getFirstOccurrenceStartAt().toString(),
        quote.getFirstOccurrenceEndAt().toString(),
        quote.getInspectorId() == null ? null : quote.getInspectorId().toString(),
        quote.getDroneId() == null ? null : quote.getDroneId().toString(),
        quote.getPricePerOccurrenceVnd().toPlainString(),
        previousPrice == null ? null : previousPrice.toPlainString(),
        quote.getUpdatedAt().toString());
  }

  private void recordAcceptedQuoteAudit(
      UserAccess.ActiveUser customer, ServiceRequest request, ServiceRequestQuote quote) {
    if (jdbcTemplate == null) {
      return;
    }
    jdbcTemplate.update(
        """
        INSERT INTO audit_events
          (actor_user_id, action, aggregate_type, aggregate_id,
           before_status, after_status, aggregate_version, safe_metadata, created_at)
        VALUES (?, 'MF2_QUOTE_ACCEPTED', 'SERVICE_REQUEST', ?, 'QUOTED', 'ACCEPTED', ?,
          jsonb_build_object('quoteId', ?::text, 'acceptedAt', ?::text,
            'firstOccurrenceStartAt', ?::text,
            'firstOccurrenceEndAt', ?::text, 'inspectorId', ?::text,
            'droneId', ?::text, 'pricePerOccurrenceVnd', ?::text), CURRENT_TIMESTAMP)
        """,
        customer.id(),
        request.getId(),
        quote.getRowVersion(),
        quote.getId().toString(),
        request.getAcceptedAt() == null ? null : request.getAcceptedAt().toString(),
        quote.getFirstOccurrenceStartAt().toString(),
        quote.getFirstOccurrenceEndAt().toString(),
        quote.getInspectorId() == null ? null : quote.getInspectorId().toString(),
        quote.getDroneId() == null ? null : quote.getDroneId().toString(),
        quote.getPricePerOccurrenceVnd().toPlainString());
  }

  private ServiceRequestResponse toAdminAssignmentResponse(ServiceRequest request) {
    return ServiceRequestResponse.forAssignmentRegistry(request);
  }

  private ServiceRequestResponse toResponse(ServiceRequest request) {
    return toResponse(request, false, null, false, null);
  }

  private ServiceRequestResponse toResponse(
      ServiceRequest request,
      boolean includeManagerContact,
      UserAccess.ActiveUser managerActor,
      boolean includeManagerMessages,
      UserAccess.ActiveUser ownerCustomer) {
    Asset asset =
        assets != null && request.getAssetId() != null
            ? assets.findById(request.getAssetId()).orElse(null)
            : null;
    return toResponse(
        request, includeManagerContact, managerActor, includeManagerMessages, ownerCustomer, asset);
  }

  private ServiceRequestResponse toResponse(
      ServiceRequest request,
      boolean includeManagerContact,
      UserAccess.ActiveUser managerActor,
      boolean includeManagerMessages,
      UserAccess.ActiveUser ownerCustomer,
      Asset asset) {
    boolean managerHasNotClaimed = managerActor != null && request.getAssignedManagerId() == null;
    ServiceManagerContactResponse managerContact = null;
    if (includeManagerContact && request.getAssignedManagerId() != null) {
      managerContact =
          users
              .findActiveServiceManager(request.getAssignedManagerId())
              .map(ServiceManagerContactResponse::from)
              .orElse(null);
    }
    boolean canClaim =
        managerActor != null
            && !managerActor.hasRole(Roles.ADMIN)
            && request.getAssignedManagerId() == null;
    List<ServiceRequestOccurrence> requestOccurrences =
        managerHasNotClaimed
            ? List.of()
            : occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId());
    Map<UUID, Asset> requestAssetMap = loadRequestAssetLookup(request, asset, requestOccurrences);
    List<UUID> buildingIds = resolveRequestAssetIds(request);
    if (buildingIds.isEmpty() && request.getAssetId() != null) {
      buildingIds = List.of(request.getAssetId());
    }
    ServiceRequestQuoteResponse quote =
        managerHasNotClaimed
            ? null
            : loadQuoteResponse(request.getId(), buildingIds, requestAssetMap);
    List<ServiceRequestResponse.ServiceRequestAssetSummary> requestAssetSummaries =
        buildingIds.stream()
            .map(
                buildingId -> {
                  Asset building = requestAssetMap.get(buildingId);
                  return new ServiceRequestResponse.ServiceRequestAssetSummary(
                      buildingId,
                      building != null ? building.getName() : null,
                      building != null ? building.getCode() : null,
                      building != null ? building.getLocationText() : null,
                      building != null ? building.getCategoryId() : null,
                      building != null ? building.getStructureHeightMeters() : null,
                      building != null ? building.getFootprintAreaSquareMeters() : null,
                      building != null ? building.getInspectionItems() : List.of());
                })
            .toList();
    List<ServiceRequestOccurrenceResponse> occurrenceResponses = List.of();
    if (!managerHasNotClaimed) {
      Map<UUID, String> droneLabels = loadDroneLabels(requestOccurrences);
      Map<UUID, String> inspectorNames = new HashMap<>();
      occurrenceResponses =
          requestOccurrences.stream()
              .map(
                  occ -> {
                    UUID occAssetId =
                        occ.getAssetId() != null ? occ.getAssetId() : request.getAssetId();
                    Asset occAsset = occAssetId != null ? requestAssetMap.get(occAssetId) : null;
                    return toOccurrenceResponse(
                            occ, request, droneLabels, inspectorNames, managerActor != null)
                        .withAssetSummary(
                            occAssetId,
                            occAsset != null ? occAsset.getName() : null,
                            occAsset != null ? occAsset.getCode() : null);
                  })
              .toList();
    }
    boolean assignedManagerViewing =
        ownerCustomer != null
            && managerActor != null
            && managerActor.id().equals(request.getAssignedManagerId());
    return ServiceRequestResponse.from(
            request,
            ownerCustomer == null ? null : ownerCustomer.fullName(),
            assignedManagerViewing ? ownerCustomer.avatarUrl() : null,
            assignedManagerViewing ? ownerCustomer.email() : null,
            assignedManagerViewing ? ownerCustomer.phoneNumber() : null,
            asset != null ? asset.getName() : null,
            asset != null ? asset.getCode() : null,
            asset != null ? asset.getLocationText() : null,
            quote,
            managerContact,
            occurrenceResponses,
            managerHasNotClaimed || !includeManagerMessages
                ? List.of()
                : messages.findByRequestIdOrderByCreatedAtAscIdAsc(request.getId()).stream()
                    .map(this::toMessageResponse)
                    .toList(),
            canClaim)
        .withRequestAssets(requestAssetSummaries);
  }

  private ServiceRequestQuoteResponse loadQuoteResponse(
      UUID requestId, List<UUID> buildingIds, Map<UUID, Asset> assetMap) {
    return quotes
        .findByRequestId(requestId)
        .map(
            quote -> {
              List<ServiceRequestQuoteItem> items =
                  quoteItems != null && quoteItems.isPresent() && quote.getId() != null
                      ? quoteItems.get().findByQuoteIdOrderBySortOrderAsc(quote.getId())
                      : List.of();
              PerAssetQuotePricing.AllocationSummary summary =
                  PerAssetQuotePricing.summarizeItems(
                      buildingIds, items, assetMap, quote.getEffectivePrice());
              return ServiceRequestQuoteResponse.from(
                  quote,
                  items,
                  summary.cycleTotalVnd(),
                  summary.perAssetPricing(),
                  summary.breakdowns());
            })
        .orElse(null);
  }

  private Map<UUID, Asset> loadRequestAssetLookup(
      ServiceRequest request, Asset primaryAsset, List<ServiceRequestOccurrence> occs) {
    Map<UUID, Asset> map = new HashMap<>();
    if (primaryAsset != null && primaryAsset.getId() != null) {
      map.put(primaryAsset.getId(), primaryAsset);
    }
    if (assets == null) {
      return map;
    }
    Set<UUID> needed = new HashSet<>();
    if (request.getAssetId() != null && !map.containsKey(request.getAssetId())) {
      needed.add(request.getAssetId());
    }
    for (UUID id : resolveRequestAssetIds(request)) {
      if (id != null && !map.containsKey(id)) {
        needed.add(id);
      }
    }
    if (occs != null) {
      for (ServiceRequestOccurrence occ : occs) {
        if (occ.getAssetId() != null && !map.containsKey(occ.getAssetId())) {
          needed.add(occ.getAssetId());
        }
      }
    }
    if (!needed.isEmpty()) {
      Iterable<Asset> found = assets.findAllById(needed);
      if (found != null) {
        for (Asset a : found) {
          map.put(a.getId(), a);
        }
      }
      for (UUID missingId : needed) {
        if (!map.containsKey(missingId)) {
          assets.findById(missingId).ifPresent(a -> map.put(missingId, a));
        }
      }
    }
    return map;
  }

  private Map<UUID, Asset> loadAssetMap(Collection<ServiceRequest> requestList) {
    if (assets == null || requestList == null || requestList.isEmpty()) {
      return Map.of();
    }
    Set<UUID> assetIds = new HashSet<>();
    List<UUID> requestIds = new java.util.ArrayList<>(requestList.size());
    for (ServiceRequest req : requestList) {
      if (req.getAssetId() != null) {
        assetIds.add(req.getAssetId());
      }
      if (req.getId() != null) {
        requestIds.add(req.getId());
      }
    }
    if (requestAssets != null && requestAssets.isPresent() && !requestIds.isEmpty()) {
      for (ServiceRequestAsset link :
          requestAssets.get().findByRequestIdInOrderBySortOrderAsc(requestIds)) {
        if (link.getAssetId() != null) {
          assetIds.add(link.getAssetId());
        }
      }
    }
    if (assetIds.isEmpty()) {
      return Map.of();
    }
    Map<UUID, Asset> map = new HashMap<>();
    for (Asset asset : assets.findAllById(assetIds)) {
      map.put(asset.getId(), asset);
    }
    return map;
  }

  private Map<UUID, UserAccess.ActiveUser> loadRequestCustomers(
      Collection<ServiceRequest> requestList) {
    if (users == null || requestList == null || requestList.isEmpty()) {
      return Map.of();
    }
    Map<UUID, UserAccess.ActiveUser> customers = new HashMap<>();
    for (ServiceRequest req : requestList) {
      UUID customerId = req.getOwnerCustomerId();
      if (customerId != null && !customers.containsKey(customerId)) {
        customers.put(customerId, users.findActiveUser(customerId).orElse(null));
      }
    }
    return customers;
  }

  private Map<UUID, String> loadDroneLabels(List<ServiceRequestOccurrence> requestOccurrences) {
    if (partners == null || requestOccurrences == null || requestOccurrences.isEmpty()) {
      return Map.of();
    }
    Set<UUID> droneIds = new HashSet<>();
    for (ServiceRequestOccurrence occ : requestOccurrences) {
      if (occ.getDroneId() != null) {
        droneIds.add(occ.getDroneId());
      }
    }
    Map<UUID, String> labels = droneIds.isEmpty() ? Map.of() : partners.findDroneLabels(droneIds);
    return labels == null ? Map.of() : labels;
  }

  /**
   * Adds the Inspector's dispatch answer, so step 4 can show "waiting for the Inspector" or
   * "reassignment required" instead of assuming every dispatch is confirmed.
   */
  private ServiceRequestOccurrenceResponse toOccurrenceResponse(
      ServiceRequestOccurrence occurrence,
      ServiceRequest request,
      Map<UUID, String> droneLabels,
      Map<UUID, String> inspectorNames,
      boolean includeInspectorBankDetails) {
    Mf2InspectionAssignment.AssignmentAcceptance acceptance =
        occurrence.getInspectionId() == null
            ? null
            : assignment
                .findAssignmentState(occurrence.getInspectionId())
                .filter(state -> state.assignmentStatus() != null)
                .orElse(null);
    int timeoutHours =
        operationsSettings
            .map(PlatformOperationsPolicyPort::getAssignmentAcceptanceTimeoutHours)
            .orElse(PlatformOperationsPolicyPort.DEFAULT_ASSIGNMENT_ACCEPTANCE_TIMEOUT_HOURS);
    Instant deadlineAt =
        acceptance != null
                && "PENDING_ACCEPTANCE".equals(acceptance.assignmentStatus())
                && acceptance.assignmentRequestedAt() != null
            ? acceptance.assignmentRequestedAt().plus(Duration.ofHours(timeoutHours))
            : null;
    String lastTimeoutInspectorName =
        occurrence.getLastTimeoutInspectorId() == null
            ? null
            : users
                .findActiveUser(occurrence.getLastTimeoutInspectorId())
                .map(UserAccess.ActiveUser::fullName)
                .orElse(null);
    String inspectorName = null;
    if (occurrence.getInspectorId() != null && users != null) {
      UUID inspectorId = occurrence.getInspectorId();
      if (!inspectorNames.containsKey(inspectorId)) {
        inspectorNames.put(
            inspectorId,
            users.findActiveUser(inspectorId).map(UserAccess.ActiveUser::fullName).orElse(null));
      }
      inspectorName = inspectorNames.get(inspectorId);
    }
    String droneLabel =
        occurrence.getDroneId() == null ? null : droneLabels.get(occurrence.getDroneId());
    UserAccess.PayoutBankDetails bankDetails =
        includeInspectorBankDetails && occurrence.getInspectorId() != null
            ? users.findInspectorPayoutBankDetails(occurrence.getInspectorId()).orElse(null)
            : null;
    return ServiceRequestOccurrenceResponse.from(occurrence, request)
        .withPayoutBankDetails(bankDetails)
        .withAssignmentAcceptance(
            acceptance == null ? null : acceptance.assignmentStatus(),
            acceptance != null && acceptance.reassignmentRequired(),
            acceptance == null ? null : acceptance.declineReason(),
            deadlineAt,
            lastTimeoutInspectorName)
        .withAssignedPartnerSummary(inspectorName, droneLabel);
  }

  private ServiceRequestMessageResponse toMessageResponse(ServiceRequestMessage message) {
    Optional<UserAccess.ActiveUser> author = users.findActiveUser(message.getAuthorUserId());
    String authorName = author.map(UserAccess.ActiveUser::fullName).orElse(null);
    String authorRole = author.map(u -> u.roles().stream().findFirst().orElse(null)).orElse(null);
    return ServiceRequestMessageResponse.from(message, authorName, authorRole);
  }

  ServiceRequest requireContractDocumentRequest(UUID actorId, UUID requestId, boolean locking) {
    UserAccess.ActiveUser actor =
        requireActor(actorId, locking ? Mf2ActorPolicy.ActorKind.MANAGER : null);
    if (locking) {
      return requireRequestForManagerLocked(actor, requestId);
    }
    if (actor.hasRole(Roles.ADMIN)) {
      return requireAdminRequest(actor, requestId);
    }
    ServiceRequest request = requireRequestForActor(actor, requestId);
    if (actor.hasRole(Roles.MANAGER)) {
      requireAssignedManager(request, actor);
    }
    return request;
  }

  private ServiceRequest requireRequestForActor(UserAccess.ActiveUser actor, UUID requestId) {
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.CUSTOMER) {
      return requireCustomerRequest(actor, requestId);
    }
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.MANAGER) {
      ServiceRequest request = requireRequestForManager(actor, requestId);
      if (!actor.hasRole(Roles.ADMIN)
          && request.getAssignedManagerId() != null
          && !request.getAssignedManagerId().equals(actor.id())) {
        throw failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL);
      }
      return request;
    }
    throw forbidden();
  }

  private ServiceRequest requireCustomerRequest(UserAccess.ActiveUser customer, UUID requestId) {
    return requests
        .findByIdAndOwnerCustomerId(requestId, customer.ownerCustomerId())
        .orElseThrow(
            () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
  }

  private ServiceRequest requireCustomerRequestLocked(
      UserAccess.ActiveUser customer, UUID requestId) {
    return requests
        .findWithLockByIdAndOwnerCustomerId(requestId, customer.ownerCustomerId())
        .orElseThrow(
            () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
  }

  private ServiceRequest requireAdminRequestLocked(UserAccess.ActiveUser admin, UUID requestId) {
    if (!admin.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    return requests
        .findWithLockById(requestId)
        .orElseThrow(
            () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
  }

  private ServiceRequest requireAdminRequest(UserAccess.ActiveUser admin, UUID requestId) {
    if (!admin.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    return requests
        .findById(requestId)
        .orElseThrow(
            () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
  }

  private ServiceRequest requireRequestForManager(UserAccess.ActiveUser manager, UUID requestId) {
    ServiceRequest request =
        requests
            .findById(requestId)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
    if (request.getAssignedManagerId() != null
        && !request.getAssignedManagerId().equals(manager.id())) {
      throw failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL);
    }
    return request;
  }

  private ServiceRequest requireRequestForManagerLocked(
      UserAccess.ActiveUser manager, UUID requestId) {
    ServiceRequest request =
        requests
            .findWithLockById(requestId)
            .orElseThrow(
                () -> failure(HttpStatus.NOT_FOUND, REQUEST_NOT_FOUND, REQUEST_NOT_FOUND_DETAIL));
    requireAssignedManager(request, manager);
    return request;
  }

  private void requireAssignedManager(ServiceRequest request, UserAccess.ActiveUser manager) {
    if (request.getAssignedManagerId() == null) {
      throw failure(
          HttpStatus.CONFLICT, "REQUEST_NOT_CLAIMED", "Claim this request before managing it");
    }
    if (!request.getAssignedManagerId().equals(manager.id())) {
      throw forbidden();
    }
  }

  private UserAccess.ActiveUser requireAdmin(UUID actorId) {
    UserAccess.ActiveUser actor = requireActor(actorId, null);
    if (!actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    return actor;
  }

  private ServiceRequestResponse withAssignmentOptions(
      UserAccess.ActiveUser actor, ServiceRequestResponse response) {
    return new ServiceRequestResponse(
        response.id(),
        response.ownerCustomerId(),
        response.ownerCustomerName(),
        response.ownerCustomerAvatarUrl(),
        response.ownerCustomerEmail(),
        response.ownerCustomerPhone(),
        response.assetId(),
        response.assetName(),
        response.assetCode(),
        response.assetLocationText(),
        response.description(),
        response.requestedFrom(),
        response.requestedUntil(),
        response.timezone(),
        response.windowStart(),
        response.windowEnd(),
        response.requestType(),
        response.recurrenceUnit(),
        response.recurrenceInterval(),
        response.occurrenceCount(),
        response.recurrenceEndDate(),
        response.status(),
        response.acceptedQuoteId(),
        response.acceptedAt(),
        response.acceptedByUserId(),
        response.acceptedTermsSnapshot(),
        response.contractFileName(),
        response.contractContentType(),
        response.contractSizeBytes(),
        response.contractUploadedAt(),
        response.depositRate(),
        response.depositStatus(),
        response.depositAmount(),
        response.depositMethod(),
        response.depositOrderCode(),
        response.depositReference(),
        response.depositNote(),
        response.depositReceiptFileName(),
        response.depositConfirmedAt(),
        response.depositRemittanceStatus(),
        response.depositRemittanceReference(),
        response.depositRemittanceNote(),
        response.depositRemittanceFileName(),
        response.depositRemittanceSubmittedAt(),
        response.depositRemittanceReviewedAt(),
        response.depositRemittanceRejectionReason(),
        response.createdAt(),
        response.currentQuote(),
        response.assignedManagerId(),
        response.managerAssignedAt(),
        response.managerAssignedByUserId(),
        response.serviceManager(),
        response.occurrences(),
        response.messages(),
        response.sourceInspectionId(),
        response.inspectionItems(),
        response.canClaim(),
        response.assetIds(),
        response.requestAssets());
  }

  private void recordManagerAssignmentAudit(
      UUID actorId,
      ServiceRequest request,
      UUID previousManagerId,
      UUID nextManagerId,
      String action) {
    if (jdbcTemplate == null) {
      return;
    }
    jdbcTemplate.update(
        """
        INSERT INTO audit_events
          (actor_user_id, action, aggregate_type, aggregate_id,
           before_status, after_status, aggregate_version, safe_metadata, created_at)
        VALUES (?, ?, 'SERVICE_REQUEST', ?, ?, ?, ?,
          jsonb_build_object('previousManagerId', ?::text, 'assignedManagerId', ?::text,
            'managerAssignedAt', ?::text), CURRENT_TIMESTAMP)
        """,
        actorId,
        "MF2_MANAGER_" + action,
        request.getId(),
        request.getStatus().name(),
        request.getStatus().name(),
        request.getRowVersion(),
        previousManagerId == null ? null : previousManagerId.toString(),
        nextManagerId == null ? null : nextManagerId.toString(),
        request.getManagerAssignedAt() == null ? null : request.getManagerAssignedAt().toString());
  }

  private UserAccess.ActiveUser requireActor(UUID actorId, Mf2ActorPolicy.ActorKind expected) {
    UserAccess.ActiveUser actor = users.findActiveUser(actorId).orElseThrow(this::forbidden);
    if (actorPolicy.actorKind(actor.roles()) == Mf2ActorPolicy.ActorKind.NONE
        && !actor.hasRole(Roles.INSPECTOR)
        && !actor.hasRole(Roles.ADMIN)) {
      throw forbidden();
    }
    if (expected != null && actorPolicy.actorKind(actor.roles()) != expected) {
      throw forbidden();
    }
    return actor;
  }

  private BusinessException forbidden() {
    return failure(HttpStatus.FORBIDDEN, "FORBIDDEN", "The actor cannot access this MF2 action");
  }

  private static BusinessException failure(HttpStatus status, String code, String detail) {
    return new BusinessException(status, code, detail);
  }

  private static String sanitizeFileName(String name) {
    if (name == null || name.isBlank()) return "signed-contract";
    String sanitized = name.replaceAll("[\\\\/\\r\\n]", "_");
    return sanitized.length() > 500 ? sanitized.substring(0, 500) : sanitized;
  }

  private static boolean hasExpectedSignature(byte[] bytes, String contentType) {
    if ("application/pdf".equals(contentType)) {
      return bytes.length >= 5
          && bytes[0] == '%'
          && bytes[1] == 'P'
          && bytes[2] == 'D'
          && bytes[3] == 'F'
          && bytes[4] == '-';
    }
    if ("application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        .equals(contentType)) {
      return bytes.length >= 4
          && bytes[0] == 0x50
          && bytes[1] == 0x4B
          && bytes[2] == 0x03
          && bytes[3] == 0x04;
    }
    if ("image/png".equals(contentType)) {
      byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
      return bytes.length >= signature.length
          && java.util.Arrays.equals(java.util.Arrays.copyOf(bytes, signature.length), signature);
    }
    if ("image/webp".equals(contentType)) {
      return bytes.length >= 12
          && bytes[0] == 'R'
          && bytes[1] == 'I'
          && bytes[2] == 'F'
          && bytes[3] == 'F'
          && bytes[8] == 'W'
          && bytes[9] == 'E'
          && bytes[10] == 'B'
          && bytes[11] == 'P';
    }
    return bytes.length >= 3
        && (bytes[0] & 0xff) == 0xff
        && (bytes[1] & 0xff) == 0xd8
        && (bytes[2] & 0xff) == 0xff;
  }

  public record SignedContractFile(
      String fileName, String contentType, Long sizeBytes, InputStream stream) {}

  public record DownloadedContract(
      String fileName, String contentType, Long sizeBytes, InputStream stream) {}

  private static final class DisabledSepayGatewayDummy implements SepayGateway {
    @Override
    public SepayPaymentLink createPaymentLink(
        long orderCode,
        long amount,
        String description,
        String accountNumber,
        String bankName,
        String accountHolder) {
      throw new BusinessException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "PAYMENT_GATEWAY_DISABLED",
          "Online payments via Sepay are not enabled. Use corporate wire transfer instead.");
    }

    @Override
    public boolean verifyWebhookApiKey(String receivedApiKey) {
      return false;
    }
  }

  private static final class DisabledVnPayGatewayDummy implements VnPayGateway {
    @Override
    public VnPayPaymentLink createPaymentUrl(
        long orderCode, long amount, String description, String clientIp, String returnUrl) {
      throw new BusinessException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "PAYMENT_GATEWAY_DISABLED",
          "Online payments via VNPay are not enabled. Use Sepay or corporate wire transfer instead.");
    }

    @Override
    public boolean verifySecureHash(
        java.util.Map<String, String> params, String receivedSecureHash) {
      return false;
    }
  }
}
