package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.shared.DemoClock;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.util.StringUtils;

@Entity
@Table(name = "service_requests")
public class ServiceRequest {

  @Id @GeneratedValue private UUID id;

  @Column(name = "owner_customer_id", nullable = false)
  private UUID ownerCustomerId;

  @Column(name = "asset_id", nullable = false)
  private UUID assetId;

  @Transient private UUID createdByUserId;

  @Column(name = "assigned_manager_id")
  private UUID assignedManagerId;

  @Column(name = "manager_assigned_at")
  private Instant managerAssignedAt;

  @Column(name = "manager_assigned_by_user_id")
  private UUID managerAssignedByUserId;

  @Column(nullable = false, length = 4000)
  private String description;

  @Column(name = "requested_from", nullable = false)
  private LocalDate requestedFrom;

  @Column(name = "requested_until", nullable = false)
  private LocalDate requestedUntil;

  @Column(nullable = false, length = 64)
  private String timezone;

  @Column(name = "window_start", nullable = false)
  private LocalTime windowStart;

  @Column(name = "window_end", nullable = false)
  private LocalTime windowEnd;

  @Enumerated(EnumType.STRING)
  @Column(name = "request_type", nullable = false, length = 16)
  private RequestType requestType;

  @Column(name = "recurrence_unit", length = 16)
  private String recurrenceUnit;

  @Column(name = "recurrence_interval")
  private Integer recurrenceInterval;

  @Column(name = "occurrence_count")
  private Integer occurrenceCount;

  @Column(name = "recurrence_end_date")
  private LocalDate recurrenceEndDate;

  @Column(name = "source_inspection_id")
  private UUID sourceInspectionId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "inspection_items", columnDefinition = "jsonb", nullable = false)
  private List<String> inspectionItems = new ArrayList<>();

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 24)
  private ServiceRequestStatus status = ServiceRequestStatus.OPEN;

  @Column(name = "refund_cancelled_at")
  private Instant refundCancelledAt;

  public Instant getRefundCancelledAt() {
    return refundCancelledAt;
  }

  @Column(name = "accepted_quote_id")
  private UUID acceptedQuoteId;

  @Column(name = "accepted_at")
  private Instant acceptedAt;

  @Column(name = "accepted_by_user_id")
  private UUID acceptedByUserId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "accepted_terms_snapshot", columnDefinition = "jsonb")
  private Map<String, Object> acceptedTermsSnapshot;

  @Column(name = "contract_object_key", length = 1000)
  private String contractObjectKey;

  @Column(name = "contract_uploaded_at")
  private Instant contractUploadedAt;

  @OneToOne(
      mappedBy = "request",
      cascade = CascadeType.ALL,
      orphanRemoval = true,
      fetch = FetchType.EAGER)
  private ServiceRequestDeposit deposit;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = DemoClock.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = DemoClock.now();

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected ServiceRequest() {}

  public ServiceRequest(
      UUID ownerCustomerId,
      UUID assetId,
      UUID createdByUserId,
      String description,
      LocalDate requestedFrom,
      LocalDate requestedUntil,
      String timezone,
      LocalTime windowStart,
      LocalTime windowEnd,
      RequestType requestType,
      String recurrenceUnit,
      Integer recurrenceInterval,
      Integer occurrenceCount,
      LocalDate recurrenceEndDate) {
    this(
        ownerCustomerId,
        assetId,
        createdByUserId,
        description,
        requestedFrom,
        requestedUntil,
        timezone,
        windowStart,
        windowEnd,
        requestType,
        recurrenceUnit,
        recurrenceInterval,
        occurrenceCount,
        recurrenceEndDate,
        null);
  }

  public ServiceRequest(
      UUID ownerCustomerId,
      UUID assetId,
      UUID createdByUserId,
      String description,
      LocalDate requestedFrom,
      LocalDate requestedUntil,
      String timezone,
      LocalTime windowStart,
      LocalTime windowEnd,
      RequestType requestType,
      String recurrenceUnit,
      Integer recurrenceInterval,
      Integer occurrenceCount,
      LocalDate recurrenceEndDate,
      UUID sourceInspectionId) {
    if (ownerCustomerId == null || assetId == null || createdByUserId == null) {
      throw new IllegalArgumentException("Request owner, asset, and creator are required");
    }
    if (requestedFrom == null || requestedUntil == null || requestedUntil.isBefore(requestedFrom)) {
      throw new IllegalArgumentException("Requested date range is invalid");
    }
    if (requestType == null) {
      throw new IllegalArgumentException("Request type is required");
    }
    if (requestType == RequestType.ONE_TIME && !requestedFrom.equals(requestedUntil)) {
      throw new IllegalArgumentException("A one-time request must use exactly one requested date");
    }
    if (!StringUtils.hasText(timezone)) {
      throw new IllegalArgumentException("Customer timezone is required");
    }
    try {
      java.time.ZoneId.of(timezone);
    } catch (java.time.DateTimeException exception) {
      throw new IllegalArgumentException("Customer timezone is invalid", exception);
    }
    if (windowStart == null || windowEnd == null || !windowEnd.isAfter(windowStart)) {
      throw new IllegalArgumentException("Daily time window is invalid");
    }
    if (description != null && description.length() > 4000) {
      throw new IllegalArgumentException("Request description must not exceed 4000 characters");
    }
    if (requestType == RequestType.ONE_TIME
        && (recurrenceUnit != null
            || recurrenceInterval != null
            || occurrenceCount != null
            || recurrenceEndDate != null)) {
      throw new IllegalArgumentException("A one-time request cannot include recurrence limits");
    }
    if (requestType == RequestType.RECURRING) {
      boolean monthlyCadence = "MONTH".equals(recurrenceUnit);
      boolean legacyCadence = "DAY".equals(recurrenceUnit) || "WEEK".equals(recurrenceUnit);
      int minimumOccurrences = monthlyCadence ? 2 : 1;
      int maximumInterval = monthlyCadence ? 120 : 52;
      boolean hasValidCount =
          occurrenceCount != null
              && occurrenceCount >= minimumOccurrences
              && occurrenceCount <= 100;
      boolean hasEndDate = recurrenceEndDate != null;
      if (hasValidCount == hasEndDate) {
        throw new IllegalArgumentException(
            "A recurring request must use exactly one valid recurrence limit");
      }
      if ((!monthlyCadence && !legacyCadence)
          || recurrenceInterval == null
          || recurrenceInterval < 1
          || recurrenceInterval > maximumInterval
          || (occurrenceCount != null && occurrenceCount < minimumOccurrences)) {
        throw new IllegalArgumentException("Recurring cadence is invalid");
      }
      if (recurrenceEndDate != null && recurrenceEndDate.isBefore(requestedFrom)) {
        throw new IllegalArgumentException("Recurrence end date must not precede requested start");
      }
    }
    this.ownerCustomerId = ownerCustomerId;
    this.assetId = assetId;
    this.createdByUserId = createdByUserId;
    this.description = StringUtils.hasText(description) ? description.trim() : "Inspection request";
    this.requestedFrom = requestedFrom;
    this.requestedUntil = requestedUntil;
    this.timezone = timezone;
    this.windowStart = windowStart;
    this.windowEnd = windowEnd;
    this.requestType = requestType;
    this.recurrenceUnit = recurrenceUnit;
    this.recurrenceInterval = recurrenceInterval;
    this.occurrenceCount = occurrenceCount;
    this.recurrenceEndDate = recurrenceEndDate;
    this.sourceInspectionId = sourceInspectionId;
    this.deposit = new ServiceRequestDeposit(this);
  }

  public UUID getId() {
    return id;
  }

  public UUID getSourceInspectionId() {
    return sourceInspectionId;
  }

  public UUID getOwnerCustomerId() {
    return ownerCustomerId;
  }

  public void markCustomerOwned(UUID ownerCustomerId) {
    this.ownerCustomerId = ownerCustomerId;
    this.updatedAt = DemoClock.now();
  }

  public UUID getAssetId() {
    return assetId;
  }

  public UUID getCreatedByUserId() {
    return createdByUserId != null ? createdByUserId : ownerCustomerId;
  }

  public UUID getAssignedManagerId() {
    return assignedManagerId;
  }

  public Instant getManagerAssignedAt() {
    return managerAssignedAt;
  }

  public UUID getManagerAssignedByUserId() {
    return managerAssignedByUserId;
  }

  public void claimByManager(UUID managerId, Instant assignedAt) {
    if (managerId == null || assignedAt == null || assignedManagerId != null) {
      throw new IllegalStateException(
          "Service request is already assigned or assignment is invalid");
    }
    assignedManagerId = managerId;
    managerAssignedByUserId = managerId;
    managerAssignedAt = assignedAt;
    updatedAt = assignedAt;
  }

  public void reassignManager(UUID managerId, UUID actorId, Instant assignedAt) {
    if (managerId == null || actorId == null || assignedAt == null) {
      throw new IllegalStateException("Service request cannot be reassigned");
    }
    assignedManagerId = managerId;
    managerAssignedByUserId = actorId;
    managerAssignedAt = assignedAt;
    updatedAt = assignedAt;
  }

  public void unassignManager(UUID actorId, Instant unassignedAt) {
    if (assignedManagerId == null || actorId == null || unassignedAt == null) {
      throw new IllegalStateException("Service request is not assigned");
    }
    assignedManagerId = null;
    managerAssignedByUserId = actorId;
    managerAssignedAt = unassignedAt;
    updatedAt = unassignedAt;
  }

  public String getDescription() {
    return description;
  }

  public LocalDate getRequestedFrom() {
    return requestedFrom;
  }

  public LocalDate getRequestedUntil() {
    return requestedUntil;
  }

  public String getTimezone() {
    return timezone;
  }

  public LocalTime getWindowStart() {
    return windowStart;
  }

  public LocalTime getWindowEnd() {
    return windowEnd;
  }

  public RequestType getRequestType() {
    return requestType;
  }

  public String getRecurrenceUnit() {
    return recurrenceUnit;
  }

  public Integer getRecurrenceInterval() {
    return recurrenceInterval;
  }

  public Integer getOccurrenceCount() {
    return occurrenceCount;
  }

  public LocalDate getRecurrenceEndDate() {
    return recurrenceEndDate;
  }

  public ServiceRequestStatus getStatus() {
    return status;
  }

  public UUID getAcceptedQuoteId() {
    return acceptedQuoteId;
  }

  public Instant getAcceptedAt() {
    return acceptedAt;
  }

  public UUID getAcceptedByUserId() {
    return acceptedByUserId;
  }

  public Map<String, Object> getAcceptedTermsSnapshot() {
    return acceptedTermsSnapshot;
  }

  public long getRowVersion() {
    return rowVersion;
  }

  public boolean hasSignedContract() {
    return StringUtils.hasText(contractObjectKey);
  }

  public String getContractObjectKey() {
    return contractObjectKey;
  }

  public String getContractFileName() {
    if (!StringUtils.hasText(contractObjectKey)) return null;
    int slash = contractObjectKey.lastIndexOf('/');
    return slash >= 0 && slash + 1 < contractObjectKey.length()
        ? contractObjectKey.substring(slash + 1)
        : contractObjectKey;
  }

  public String getContractContentType() {
    String fileName = getContractFileName();
    if (fileName == null) return null;
    String lower = fileName.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".docx"))
      return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    if (lower.endsWith(".png")) return "image/png";
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
    return "application/pdf";
  }

  public Long getContractSizeBytes() {
    return null;
  }

  public Instant getContractUploadedAt() {
    return contractUploadedAt;
  }

  private ServiceRequestDeposit ensureDeposit() {
    if (this.deposit == null) {
      this.deposit = new ServiceRequestDeposit(this);
    }
    return this.deposit;
  }

  public BigDecimal getDepositRate() {
    return deposit != null
        ? deposit.getDepositRate()
        : InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE;
  }

  public DepositStatus getDepositStatus() {
    return deposit != null ? deposit.getDepositStatus() : DepositStatus.PENDING;
  }

  public boolean isDepositPaid() {
    return deposit != null && deposit.isDepositPaid();
  }

  public BigDecimal getDepositAmount() {
    return deposit != null ? deposit.getDepositAmount() : null;
  }

  public String getDepositMethod() {
    return deposit != null ? deposit.getDepositMethod() : null;
  }

  public Long getDepositOrderCode() {
    return deposit != null ? deposit.getDepositOrderCode() : null;
  }

  public String getDepositReference() {
    return deposit != null ? deposit.getDepositReference() : null;
  }

  public String getDepositNote() {
    return deposit != null ? deposit.getDepositNote() : null;
  }

  public String getDepositReceiptObjectKey() {
    return null;
  }

  public String getDepositReceiptFileName() {
    return null;
  }

  public String getDepositReceiptContentType() {
    return null;
  }

  public Long getDepositReceiptSizeBytes() {
    return null;
  }

  public String getDepositReceiptChecksum() {
    return null;
  }

  public Instant getDepositConfirmedAt() {
    return deposit != null ? deposit.getDepositConfirmedAt() : null;
  }

  public UUID getDepositConfirmedByUserId() {
    return null;
  }

  public boolean hasDepositReceipt() {
    return false;
  }

  public DepositRemittanceStatus getDepositRemittanceStatus() {
    return DepositRemittanceStatus.NOT_REQUIRED;
  }

  public String getDepositRemittanceReference() {
    return null;
  }

  public String getDepositRemittanceNote() {
    return null;
  }

  public String getDepositRemittanceObjectKey() {
    return null;
  }

  public String getDepositRemittanceFileName() {
    return null;
  }

  public String getDepositRemittanceContentType() {
    return null;
  }

  public Long getDepositRemittanceSizeBytes() {
    return null;
  }

  public String getDepositRemittanceChecksum() {
    return null;
  }

  public Instant getDepositRemittanceSubmittedAt() {
    return null;
  }

  public UUID getDepositRemittanceSubmittedByUserId() {
    return null;
  }

  public Instant getDepositRemittanceReviewedAt() {
    return null;
  }

  public UUID getDepositRemittanceReviewedByUserId() {
    return null;
  }

  public String getDepositRemittanceRejectionReason() {
    return null;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void markQuoted() {
    if (status != ServiceRequestStatus.OPEN && status != ServiceRequestStatus.QUOTED) {
      throw new IllegalStateException("Request is not accepting quote revisions");
    }
    status = ServiceRequestStatus.QUOTED;
    updatedAt = DemoClock.now();
  }

  public void acceptQuote(ServiceRequestQuote quote, UUID userId) {
    if (status != ServiceRequestStatus.QUOTED
        || acceptedQuoteId != null
        || quote == null
        || userId == null
        || !id.equals(quote.getRequestId())) {
      throw new IllegalStateException("Request cannot accept this quote");
    }
    acceptedQuoteId = quote.getId();
    acceptedAt = DemoClock.now();
    acceptedByUserId = userId;
    acceptedTermsSnapshot = acceptedTerms(quote, acceptedAt, userId);
    status = ServiceRequestStatus.ACCEPTED;
    updatedAt = acceptedAt;
  }

  private Map<String, Object> acceptedTerms(ServiceRequestQuote quote, Instant at, UUID userId) {
    // The partner Inspector and drone are not part of the accepted commercial terms; they are
    // chosen at dispatch and confirmed by the Inspector afterwards.
    Map<String, Object> terms = new LinkedHashMap<>();
    terms.put("quoteId", quote.getId());
    terms.put("firstOccurrenceStartAt", quote.getFirstOccurrenceStartAt());
    terms.put("firstOccurrenceEndAt", quote.getFirstOccurrenceEndAt());
    terms.put("pricePerOccurrenceVnd", quote.getPricePerOccurrenceVnd());
    terms.put("requiredDroneFeatureCodes", quote.getRequiredDroneFeatureCodes());
    terms.put("issuedByUserId", quote.getIssuedByUserId());
    terms.put("acceptedAt", at);
    terms.put("acceptedByUserId", userId);
    return Collections.unmodifiableMap(terms);
  }

  public void recordSignedContract(String objectKey) {
    if ((status != ServiceRequestStatus.ACCEPTED
            && status != ServiceRequestStatus.CONTRACT_SIGNED
            && status != ServiceRequestStatus.ASSIGNED)
        || acceptedQuoteId == null) {
      throw new IllegalStateException("A quote must be accepted before contract upload");
    }
    if (!StringUtils.hasText(objectKey)) {
      throw new IllegalArgumentException("Contract object key is required");
    }
    contractObjectKey = objectKey.trim();
    contractUploadedAt = DemoClock.now();
    if (status == ServiceRequestStatus.ACCEPTED) status = ServiceRequestStatus.CONTRACT_SIGNED;
    updatedAt = contractUploadedAt;
  }

  public void initializeDepositTerms(BigDecimal ratePercent, BigDecimal totalContractAmount) {
    ensureDeposit().initializeDepositTerms(ratePercent, totalContractAmount);
    this.updatedAt = DemoClock.now();
  }

  public void assignDepositSepayOrder(long orderCode) {
    assignDepositGatewayOrder(orderCode, "SEPAY");
  }

  public void assignDepositVnPayOrder(long orderCode) {
    assignDepositGatewayOrder(orderCode, "VNPAY");
  }

  private void assignDepositGatewayOrder(long orderCode, String method) {
    if (!hasSignedContract()) {
      throw new IllegalStateException("Signed contract is required before deposit payment");
    }
    ensureDeposit().assignDepositGatewayOrder(orderCode, method);
    this.updatedAt = DemoClock.now();
  }

  public void clearUnpaidDepositOrder(long expectedOrderCode, String expectedMethod) {
    ensureDeposit().clearUnpaidDepositOrder(expectedOrderCode, expectedMethod);
    this.updatedAt = DemoClock.now();
  }

  public void clearAnyUnpaidDepositOrder() {
    ensureDeposit().clearAnyUnpaidDepositOrder();
    this.updatedAt = DemoClock.now();
  }

  public void confirmOnlineDeposit(String reference, BigDecimal amount, String method) {
    if (!hasSignedContract()) {
      throw new IllegalStateException("Signed contract is required before deposit confirmation");
    }
    if (isDepositPaid()) {
      return;
    }
    ensureDeposit().confirmOnlineDeposit(reference, amount, method);
    this.updatedAt =
        deposit.getDepositConfirmedAt() != null ? deposit.getDepositConfirmedAt() : DemoClock.now();
  }

  public void recordSignedContract(
      String objectKey,
      String fileName,
      String contentType,
      long size,
      String checksum,
      UUID uploadedBy) {
    if (!StringUtils.hasText(objectKey) || !StringUtils.hasText(fileName)) {
      throw new IllegalArgumentException("Contract file metadata is required");
    }
    String keyWithFileName =
        objectKey.endsWith("/" + fileName) ? objectKey : objectKey + "/" + fileName;
    recordSignedContract(keyWithFileName);
  }

  public void markAssigned() {
    status = ServiceRequestStatus.ASSIGNED;
    updatedAt = DemoClock.now();
  }

  public void reopenForAssignment() {
    if (status == ServiceRequestStatus.ASSIGNED) {
      status = ServiceRequestStatus.CONTRACT_SIGNED;
      updatedAt = DemoClock.now();
    }
  }

  /**
   * Reconciles request lifecycle state after an occurrence is cancelled: transitions to {@code
   * CANCELLED} once every occurrence is cancelled, reopens {@code ASSIGNED -> CONTRACT_SIGNED} if
   * non-cancelled occurrences remain unassigned, or completes {@code CONTRACT_SIGNED -> ASSIGNED}
   * once every remaining non-cancelled occurrence is assigned.
   */
  public boolean syncStatusAfterOccurrenceCancellation(
      List<ServiceRequestOccurrence> allOccurrences) {
    if (allOccurrences == null || allOccurrences.isEmpty()) {
      return false;
    }
    boolean allCancelled =
        allOccurrences.stream()
            .allMatch(
                occ -> occ.getStatus() == ServiceRequestOccurrence.OccurrenceStatus.CANCELLED);
    if (allCancelled) {
      if (status != ServiceRequestStatus.CANCELLED) {
        if (status != ServiceRequestStatus.CANCELLED) refundCancelledAt = DemoClock.now();
        status = ServiceRequestStatus.CANCELLED;
        updatedAt = DemoClock.now();
        return true;
      }
      return false;
    }
    boolean anyAssigned =
        allOccurrences.stream()
            .anyMatch(occ -> occ.getStatus() == ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);
    boolean anyPending =
        allOccurrences.stream()
            .anyMatch(
                occ ->
                    occ.getStatus()
                        == ServiceRequestOccurrence.OccurrenceStatus.PENDING_ASSIGNMENT);
    if (!anyAssigned && status == ServiceRequestStatus.ASSIGNED) {
      status = ServiceRequestStatus.CONTRACT_SIGNED;
      updatedAt = DemoClock.now();
      return true;
    }
    if (anyAssigned && !anyPending && status == ServiceRequestStatus.CONTRACT_SIGNED) {
      status = ServiceRequestStatus.ASSIGNED;
      updatedAt = DemoClock.now();
      return true;
    }
    return false;
  }

  public void cancelOpenOrQuoted() {
    if (status == ServiceRequestStatus.CANCELLED) {
      return;
    }
    if (status != ServiceRequestStatus.OPEN && status != ServiceRequestStatus.QUOTED) {
      throw new IllegalStateException(
          "Accepted or assigned requests must cancel their scheduled occurrences or inspections");
    }
    if (status != ServiceRequestStatus.CANCELLED) refundCancelledAt = DemoClock.now();
    status = ServiceRequestStatus.CANCELLED;
    updatedAt = DemoClock.now();
  }

  public void cancelWhenAllOccurrencesCancelled() {
    if (status == ServiceRequestStatus.CANCELLED) {
      return;
    }
    if (status != ServiceRequestStatus.CONTRACT_SIGNED && status != ServiceRequestStatus.ASSIGNED) {
      throw new IllegalStateException(
          "Only signed or assigned requests may transition to cancelled from occurrences");
    }
    if (status != ServiceRequestStatus.CANCELLED) refundCancelledAt = DemoClock.now();
    status = ServiceRequestStatus.CANCELLED;
    updatedAt = DemoClock.now();
  }

  public List<String> getInspectionItems() {
    return inspectionItems == null ? List.of() : Collections.unmodifiableList(inspectionItems);
  }

  public void setInspectionItems(List<String> items) {
    if (items == null || items.isEmpty()) {
      this.inspectionItems = new ArrayList<>();
    } else {
      LinkedHashSet<String> cleaned = new LinkedHashSet<>();
      for (String item : items) {
        if (item == null) continue;
        String trimmed = item.trim();
        if (!trimmed.isEmpty()) {
          cleaned.add(trimmed);
        }
      }
      this.inspectionItems = new ArrayList<>(cleaned);
    }
    this.updatedAt = DemoClock.now();
  }

  public enum RequestType {
    ONE_TIME,
    RECURRING
  }

  public enum ServiceRequestStatus {
    OPEN,
    QUOTED,
    ACCEPTED,
    CONTRACT_SIGNED,
    ASSIGNED,
    CANCELLED
  }

  public enum DepositStatus {
    PENDING,
    PAID
  }

  public enum DepositRemittanceStatus {
    NOT_REQUIRED,
    PENDING_REMITTANCE,
    SUBMITTED,
    CONFIRMED,
    REJECTED
  }
}
