package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.contracts.repository.InspectorReceivableRepository;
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
import java.util.UUID;

@Entity
@Table(name = "service_request_occurrences")
public class ServiceRequestOccurrence {

  @Id @GeneratedValue private UUID id;

  @Column(name = "request_id", nullable = false)
  private UUID requestId;

  @Column(name = "occurrence_index", nullable = false)
  private int occurrenceIndex;

  @Column(name = "asset_id")
  private UUID assetId;

  @Column(name = "planned_start_at", nullable = false)
  private Instant plannedStartAt;

  @Column(name = "planned_end_at", nullable = false)
  private Instant plannedEndAt;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 24)
  private OccurrenceStatus status = OccurrenceStatus.PENDING_ASSIGNMENT;

  @Column(name = "inspector_id")
  private UUID inspectorId;

  @Column(name = "drone_id")
  private UUID droneId;

  @Column(name = "inspection_id", unique = true)
  private UUID inspectionId;

  @Column(name = "last_timeout_cancelled_at")
  private Instant lastTimeoutCancelledAt;

  @Column(name = "last_timeout_inspector_id")
  private UUID lastTimeoutInspectorId;

  @Column(name = "deposit_allocated_amount", precision = 15, scale = 2)
  private BigDecimal depositAllocatedAmount;

  @Transient private Instant legacyDepositPaidAt;

  @OneToOne(
      mappedBy = "occurrence",
      cascade = CascadeType.ALL,
      orphanRemoval = true,
      fetch = FetchType.EAGER)
  private ServiceInvoice invoice;

  @OneToOne(
      mappedBy = "occurrence",
      cascade = CascadeType.ALL,
      orphanRemoval = true,
      fetch = FetchType.EAGER)
  private ServicePayment payment;

  @OneToOne(
      mappedBy = "occurrence",
      cascade = CascadeType.ALL,
      orphanRemoval = true,
      fetch = FetchType.EAGER)
  private InspectorPayout payout;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = DemoClock.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = DemoClock.now();

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected ServiceRequestOccurrence() {}

  public ServiceRequestOccurrence(
      UUID requestId, int occurrenceIndex, Instant plannedStartAt, Instant plannedEndAt) {
    if (requestId == null
        || occurrenceIndex < 1
        || plannedStartAt == null
        || plannedEndAt == null
        || !plannedEndAt.isAfter(plannedStartAt)) {
      throw new IllegalArgumentException("Occurrence details are invalid");
    }
    this.requestId = requestId;
    this.occurrenceIndex = occurrenceIndex;
    this.plannedStartAt = plannedStartAt;
    this.plannedEndAt = plannedEndAt;
    this.invoice = new ServiceInvoice(this);
    this.payment = new ServicePayment(this);
    this.payout = new InspectorPayout(this);
  }

  public void snapshotFinance(BigDecimal totalPrice, BigDecimal commissionRate) {
    invoice.snapshotFinance(totalPrice, commissionRate);
    this.updatedAt = DemoClock.now();
  }

  public UUID getAssetId() {
    return assetId;
  }

  public void setAssetId(UUID assetId) {
    this.assetId = assetId;
  }

  public boolean isDepositPaid() {
    return hasPaidContractDepositAllocation();
  }

  private boolean hasPaidContractDepositAllocation() {
    // Allocations are persisted only once contract deposit settlement is confirmed.
    return depositAllocatedAmount != null && depositAllocatedAmount.signum() > 0;
  }

  public BigDecimal getDepositRate() {
    if (hasPaidContractDepositAllocation()
        && getTotalPrice() != null
        && getTotalPrice().signum() > 0) {
      return depositAllocatedAmount
          .multiply(BigDecimal.valueOf(100))
          .divide(getTotalPrice(), 2, java.math.RoundingMode.HALF_UP);
    }
    return ServicePayment.DEFAULT_DEPOSIT_RATE;
  }

  public BigDecimal getDepositAmount() {
    if (hasPaidContractDepositAllocation()) {
      return depositAllocatedAmount;
    }
    BigDecimal total = getTotalPrice();
    if (total == null || total.signum() <= 0) {
      return null;
    }
    return total
        .multiply(getDepositRate())
        .divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
  }

  public BigDecimal getBalanceAmount() {
    if (hasPaidContractDepositAllocation() && getTotalPrice() != null) {
      return getTotalPrice().subtract(depositAllocatedAmount).max(BigDecimal.ZERO);
    }
    BigDecimal total = getTotalPrice();
    BigDecimal deposit = getDepositAmount();
    if (total == null) {
      return null;
    }
    return deposit != null ? total.subtract(deposit) : total;
  }

  /** Amount due after deducting a paid deposit, or the full total if no deposit was paid. */
  public BigDecimal getRemainingBalanceDue() {
    if (isDepositPaid() && getBalanceAmount() != null) {
      return getBalanceAmount();
    }
    return getTotalPrice();
  }

  public String getDepositStatus() {
    return isDepositPaid() ? "PAID" : "UNPAID";
  }

  public Long getDepositOrderCode() {
    return null;
  }

  public Instant getDepositPaidAt() {
    return legacyDepositPaidAt;
  }

  public void confirmDeposit(String reference, String method, Instant paidAt) {
    if (hasPaidContractDepositAllocation()) {
      return;
    }
    BigDecimal defaultDeposit = getDepositAmount();
    if (defaultDeposit != null && defaultDeposit.signum() > 0) {
      this.depositAllocatedAmount = defaultDeposit.setScale(2, java.math.RoundingMode.HALF_UP);
    }
    this.legacyDepositPaidAt = paidAt != null ? paidAt : DemoClock.now();
    this.updatedAt = DemoClock.now();
  }

  public void snapshotFinance(
      String currency,
      BigDecimal totalPrice,
      BigDecimal commissionRate,
      BigDecimal commissionAmount,
      BigDecimal inspectorNetPayout) {
    snapshotFinance(totalPrice, commissionRate);
  }

  public void acceptReport() {
    invoice.acceptReport();
    payment.paymentDue();
    updatedAt = DemoClock.now();
  }

  public void acceptReport(UUID versionId, UUID customerUserId) {
    if (versionId == null || customerUserId == null) {
      throw new IllegalArgumentException("Report version and customer user are required");
    }
    acceptReport();
  }

  public void startPaymentDueWindow(java.time.Duration dueWindow) {
    Instant acceptedAt = invoice.getReportAcceptedAt();
    if (acceptedAt == null) {
      throw new IllegalStateException("Report must be accepted before starting payment deadline");
    }
    payment.startPaymentDueWindow(acceptedAt, dueWindow);
    updatedAt = DemoClock.now();
  }

  public void markPayoutEligible() {
    payout.markEligible();
    updatedAt = DemoClock.now();
  }

  public void confirmPayment(String reference, BigDecimal amount, UUID managerUserId) {
    validatePayment(reference, amount);
    payment.confirm(reference, "MANUAL_WIRE", amount, managerUserId, getPayoutAdvanceAmount());
    if (payout != null) {
      payout.markEligible();
    }
    updatedAt = payment.getPaymentConfirmedAt();
  }

  public void assignSepayOrder(long orderCode) {
    payment.assignSepayOrder(orderCode);
    updatedAt = DemoClock.now();
  }

  public void assignSepayOrder(long orderCode, String paymentLinkId) {
    assignSepayOrder(orderCode);
  }

  public void assignVnPayOrder(long orderCode) {
    payment.assignVnPayOrder(orderCode);
    updatedAt = DemoClock.now();
  }

  public void confirmOnlinePayment(String reference, BigDecimal amount, String method) {
    validatePayment(reference, amount);
    payment.confirm(reference, method, amount, null, getPayoutAdvanceAmount());
    if (payout != null) {
      payout.markEligible();
    }
    updatedAt = payment.getPaymentConfirmedAt();
  }

  public boolean canRequestFullRefund(Instant now, int days) {
    Instant paid = getPaymentConfirmedAt();
    return getPaymentStatus() == OccurrencePaymentStatus.PAID
        && paid != null
        && !now.isBefore(paid)
        && now.isBefore(paid.plus(java.time.Duration.ofDays(days)))
        && getTotalPrice() != null
        && getTotalPrice().signum() > 0
        && getRefundedAmount().signum() == 0
        && payout != null
        && !payout.isHeldForRefund()
        && getRefunds().stream()
            .noneMatch(r -> r.getStatus() == ServiceRefund.RefundStatus.INITIATED);
  }

  public ServiceRefund requestFullRefund(String reason, UUID customerId, int days) {
    if (!canRequestFullRefund(DemoClock.now(), days)) {
      throw new IllegalStateException("This payment is not eligible for a full refund request");
    }
    return initiateRefund(
        getTotalPrice(),
        "FULL-" + UUID.randomUUID(),
        reason,
        BigDecimal.ZERO,
        getPayoutStatus() == OccurrencePayoutStatus.PAID ? getTotalPrice() : BigDecimal.ZERO,
        customerId);
  }

  public ServiceRefund initiateRefund(
      BigDecimal amount,
      String requestReference,
      String reason,
      BigDecimal inspectorReceivableAmount,
      BigDecimal platformAbsorbedAmount,
      UUID managerId) {
    if (payment.getRefunds().stream()
        .anyMatch(r -> r.getStatus() == ServiceRefund.RefundStatus.INITIATED)) {
      throw new IllegalStateException("An existing refund must be completed or cancelled first");
    }
    boolean payoutAlreadyDisbursed = payout.getPayoutStatus() == OccurrencePayoutStatus.PAID;
    if (payoutAlreadyDisbursed && inspectorId == null) {
      throw new IllegalStateException("A completed Inspector payout must retain its recipient");
    }
    if (amount == null || amount.signum() <= 0) {
      throw new IllegalArgumentException("Refund amount must be positive");
    }
    BigDecimal receivable = requireNonNegative(inspectorReceivableAmount, "Inspector receivable");
    BigDecimal absorbed = requireNonNegative(platformAbsorbedAmount, "Platform absorbed amount");
    BigDecimal existingReceivablePlans =
        payment.getRefunds().stream()
            .filter(refund -> refund.getStatus() == ServiceRefund.RefundStatus.COMPLETED)
            .map(ServiceRefund::getInspectorReceivableAmount)
            .filter(java.util.Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    if (payoutAlreadyDisbursed
        && (receivable.add(absorbed).compareTo(amount.setScale(2, java.math.RoundingMode.HALF_UP))
                != 0
            || payout.getFinalPayoutAmount() == null
            || existingReceivablePlans.add(receivable).compareTo(payout.getFinalPayoutAmount())
                > 0)) {
      throw new IllegalArgumentException(
          "Post-payout recovery must equal the planned amount and cannot exceed the paid payout");
    }
    if (!payoutAlreadyDisbursed && (receivable.signum() != 0 || absorbed.signum() != 0)) {
      throw new IllegalArgumentException(
          "Inspector receivable and absorption plans apply only after payout was disbursed");
    }
    ServiceRefund refund =
        payment.initiateRefund(
            getTotalPrice(),
            amount,
            requestReference,
            reason,
            receivable,
            absorbed,
            managerId,
            payoutAlreadyDisbursed);
    updatedAt = DemoClock.now();
    return refund;
  }

  public void completeRefund(
      UUID refundId,
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal platformAbsorbedAmount,
      String externalReference,
      UUID managerId,
      InspectorReceivableRepository receivables) {
    ServiceRefund refund = findRefund(refundId);
    if (refund.isCustomerFullRefund()) {
      if (getCommissionAmount() == null || refund.getAmount().compareTo(getTotalPrice()) != 0)
        throw new IllegalStateException("Full refund requires the original invoice");
      inspectorPayoutReduction = BigDecimal.ZERO;
      platformCommissionAdjustment = getCommissionAmount();
      platformAbsorbedAmount = refund.getAmount().subtract(platformCommissionAdjustment);
      refund.setFullRefundPlan(platformAbsorbedAmount);
    }
    if (payment.getRefunds().stream()
        .anyMatch(
            existing ->
                !existing.getId().equals(refundId)
                    && existing.getStatus() == ServiceRefund.RefundStatus.COMPLETED
                    && existing.isAllocationMissing())) {
      throw new IllegalStateException(
          "Reconcile legacy refunds before completing this refund allocation");
    }
    validateRefundAllocationWithinFinancialBreakdown(
        refundId, refund.getAmount(), inspectorPayoutReduction, platformCommissionAdjustment);
    BigDecimal normalizedInspectorReduction =
        requireNonNegative(inspectorPayoutReduction, "Inspector payout reduction");
    BigDecimal normalizedAllocationCommission =
        requireNonNegative(platformCommissionAdjustment, "Platform commission adjustment");
    BigDecimal normalizedAllocationAbsorbed =
        requireNonNegative(platformAbsorbedAmount, "Platform absorbed amount");
    BigDecimal allocationTotal =
        normalizedInspectorReduction
            .add(normalizedAllocationCommission)
            .add(normalizedAllocationAbsorbed);
    if (allocationTotal.compareTo(refund.getAmount()) != 0) {
      throw new IllegalArgumentException("Refund allocation must exactly equal the refund amount");
    }
    BigDecimal intendedReceivable =
        requireNonNegative(refund.getInspectorReceivableAmount(), "Inspector receivable");
    BigDecimal intendedAbsorbed =
        requireNonNegative(refund.getPlatformAbsorbedPlanAmount(), "Platform absorbed plan");
    boolean hasPostPayoutPlan = intendedReceivable.signum() > 0 || intendedAbsorbed.signum() > 0;
    if (payout.getPayoutStatus() == OccurrencePayoutStatus.PAID) {
      if (hasPostPayoutPlan
          && (normalizedInspectorReduction.compareTo(intendedReceivable) != 0
              || normalizedAllocationAbsorbed.compareTo(intendedAbsorbed) != 0)) {
        throw new IllegalArgumentException(
            "Completed allocation differs from the initiated receivable/platform plan");
      }
      if (!hasPostPayoutPlan) {
        BigDecimal existingReceivablePlans =
            payment.getRefunds().stream()
                .filter(existing -> !existing.getId().equals(refundId))
                .filter(existing -> existing.getStatus() == ServiceRefund.RefundStatus.COMPLETED)
                .map(ServiceRefund::getInspectorReceivableAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (normalizedInspectorReduction.signum() > 0
            && (payout.getFinalPayoutAmount() == null
                || existingReceivablePlans
                        .add(normalizedInspectorReduction)
                        .compareTo(payout.getFinalPayoutAmount())
                    > 0)) {
          throw new IllegalArgumentException("Post-payout recovery cannot exceed the paid payout");
        }
        refund.syncPostPayoutRecoveryPlan(
            normalizedInspectorReduction, normalizedAllocationAbsorbed);
      }
    }
    if (payout.getPayoutStatus() != OccurrencePayoutStatus.PAID
        && getInspectorPayoutTransferDue() != null
        && normalizedInspectorReduction.compareTo(getInspectorPayoutTransferDue()) > 0) {
      throw new IllegalArgumentException("Refund cannot exceed the unpaid Inspector payout");
    }
    payment.completeRefund(
        refund,
        inspectorPayoutReduction,
        platformCommissionAdjustment,
        platformAbsorbedAmount,
        externalReference,
        managerId,
        getTotalPrice());
    if (payout.getPayoutStatus() == OccurrencePayoutStatus.PAID
        && refund.getInspectorReceivableAmount().signum() > 0
        && receivables.findByRefundId(refund.getId()).isEmpty()) {
      receivables.save(
          new InspectorReceivable(
              refund.getId(),
              this,
              inspectorId,
              refund.getInspectorReceivableAmount(),
              externalReference,
              "Inspector payout recovery for customer refund " + refund.getRequestReference(),
              managerId));
    }
    releaseRefundHoldIfResolved();
    updatedAt = DemoClock.now();
  }

  public void cancelRefund(UUID refundId, String reason, UUID managerId) {
    payment.cancelRefund(findRefund(refundId), reason, managerId);
    releaseRefundHoldIfResolved();
    updatedAt = DemoClock.now();
  }

  private ServiceRefund findRefund(UUID refundId) {
    return payment.getRefunds().stream()
        .filter(refund -> refundId.equals(refund.getId()))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Refund not found for occurrence"));
  }

  public java.util.List<InspectorReceivable> getInspectorReceivables(
      InspectorReceivableRepository receivables) {
    return receivables.findAllByOccurrenceId(id);
  }

  private BigDecimal requireNonNegative(BigDecimal value, String label) {
    if (value == null || value.signum() < 0)
      throw new IllegalArgumentException(label + " must be non-negative");
    return value.setScale(2, java.math.RoundingMode.HALF_UP);
  }

  private void releaseRefundHoldIfResolved() {
    boolean hasPending =
        payment.getRefunds().stream()
            .anyMatch(refund -> refund.getStatus() == ServiceRefund.RefundStatus.INITIATED);
    boolean hasUnallocatedLegacy =
        payment.getRefunds().stream()
            .anyMatch(
                refund ->
                    refund.getStatus() == ServiceRefund.RefundStatus.COMPLETED
                        && refund.isAllocationMissing());
    if (!hasPending
        && !hasUnallocatedLegacy
        && payout.getPayoutStatus() != OccurrencePayoutStatus.PAID) {
      payout.releaseRefundHold();
    }
  }

  public void reconcileRefundAllocation(
      UUID refundId,
      BigDecimal inspectorReceivablePlan,
      BigDecimal platformAbsorbedPlan,
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal platformAbsorbedAmount,
      UUID managerId,
      String reference,
      String note,
      InspectorReceivableRepository receivables) {
    ServiceRefund refund = findRefund(refundId);
    if (refund.getStatus() != ServiceRefund.RefundStatus.COMPLETED
        || !refund.isAllocationMissing()) {
      throw new IllegalStateException(
          "Only a completed legacy refund with missing allocation can be reconciled");
    }
    validateRefundAllocationWithinFinancialBreakdown(
        refundId, refund.getAmount(), inspectorPayoutReduction, platformCommissionAdjustment);
    BigDecimal platformAmount =
        requireNonNegative(platformAbsorbedAmount, "Platform absorbed amount");
    BigDecimal total =
        inspectorPayoutReduction.add(platformCommissionAdjustment).add(platformAmount);
    if (total.compareTo(refund.getAmount()) != 0)
      throw new IllegalArgumentException("Allocation must equal legacy refund amount");
    BigDecimal normalizedInspectorReduction =
        requireNonNegative(inspectorPayoutReduction, "Inspector payout reduction");
    BigDecimal receivableAmount =
        payout.getPayoutStatus() == OccurrencePayoutStatus.PAID
            ? normalizedInspectorReduction
            : BigDecimal.ZERO;
    BigDecimal normalizedReceivablePlan =
        requireNonNegative(inspectorReceivablePlan, "Inspector receivable plan");
    BigDecimal normalizedPlatformPlan =
        requireNonNegative(platformAbsorbedPlan, "Platform absorbed plan");
    if (payout.getPayoutStatus() == OccurrencePayoutStatus.PAID
        && (receivableAmount.compareTo(normalizedReceivablePlan) != 0
            || platformAmount.compareTo(normalizedPlatformPlan) != 0
            || payout.getFinalPayoutAmount() == null
            || normalizedReceivablePlan.compareTo(payout.getFinalPayoutAmount()) > 0)) {
      throw new IllegalArgumentException(
          "Legacy recovery allocation must match the reviewed receivable plan");
    }
    if (payout.getPayoutStatus() != OccurrencePayoutStatus.PAID
        && normalizedReceivablePlan.signum() != 0) {
      throw new IllegalArgumentException(
          "Inspector receivable plan applies only after payout was disbursed");
    }
    refund.setLegacyRecoveryPlan(normalizedReceivablePlan, normalizedPlatformPlan);
    payment.reconcileLegacyRefundAllocation(
        refund,
        inspectorPayoutReduction,
        platformCommissionAdjustment,
        platformAmount,
        managerId,
        reference,
        note);
    if (receivableAmount.signum() > 0 && receivables.findByRefundId(refund.getId()).isEmpty()) {
      receivables.save(
          new InspectorReceivable(
              refund.getId(), this, inspectorId, receivableAmount, reference, note, managerId));
    }
    releaseRefundHoldIfResolved();
    updatedAt = DemoClock.now();
  }

  public void recordReceivableRecovery(
      UUID receivableId,
      BigDecimal amount,
      String reference,
      String note,
      UUID managerId,
      InspectorReceivableRepository receivables) {
    InspectorReceivable receivable =
        receivables
            .findByIdForUpdate(receivableId)
            .orElseThrow(() -> new IllegalArgumentException("Inspector receivable not found"));
    if (!id.equals(receivable.getOccurrenceId()))
      throw new IllegalArgumentException("Receivable belongs to another occurrence");
    receivable.recordRecovery(amount, reference, note, managerId);
    receivables.save(receivable);
  }

  private void validateRefundAllocationWithinFinancialBreakdown(
      UUID refundId,
      BigDecimal refundAmount,
      BigDecimal inspectorReduction,
      BigDecimal commissionAdjustment) {
    if (refundAmount == null || refundAmount.signum() <= 0) {
      throw new IllegalArgumentException("Refund amount must be positive");
    }
    validateAllocationComponent(
        refundId, inspectorReduction, getInspectorNetPayout(), "Inspector payout");
    validateAllocationComponent(
        refundId, commissionAdjustment, getCommissionAmount(), "Platform commission");
  }

  private void validateAllocationComponent(
      UUID refundId, BigDecimal requested, BigDecimal maximum, String label) {
    if (requested == null || requested.signum() < 0) {
      throw new IllegalArgumentException(label + " refund allocation must be non-negative");
    }
    if (maximum == null) {
      if (requested.signum() != 0) {
        throw new IllegalArgumentException(
            label + " allocation is unavailable for this occurrence");
      }
      return;
    }
    BigDecimal prior = BigDecimal.ZERO;
    for (ServiceRefund refund : payment.getRefunds()) {
      if (!refund.getId().equals(refundId)
          && refund.getStatus() != ServiceRefund.RefundStatus.COMPLETED) {
        continue;
      }
      if (refund.getId().equals(refundId)) {
        continue;
      }
      BigDecimal priorValue =
          switch (label) {
            case "Inspector payout" -> refund.getInspectorPayoutReduction();
            case "Platform commission" -> refund.getPlatformCommissionAdjustment();
            default -> BigDecimal.ZERO;
          };
      if (priorValue == null) {
        if (refund.getStatus() == ServiceRefund.RefundStatus.COMPLETED
            && refund.isAllocationMissing()) {
          continue;
        }
        throw new IllegalStateException(
            "Existing refund allocation must be reconciled before recording another refund");
      }
      prior = prior.add(priorValue);
    }
    if (prior.add(requested).compareTo(maximum) > 0) {
      throw new IllegalArgumentException(label + " refund allocation exceeds the remaining amount");
    }
  }

  private void validateRecordedRefundAllocations(
      BigDecimal inspectorReduction,
      BigDecimal commissionAdjustment,
      BigDecimal platformAbsorbedAmount) {
    BigDecimal[] requested = {inspectorReduction, commissionAdjustment, platformAbsorbedAmount};
    BigDecimal[] recorded = {
      sumRefundAllocation(ServiceRefund::getInspectorPayoutReduction),
      sumRefundAllocation(ServiceRefund::getPlatformCommissionAdjustment),
      sumRefundAllocation(ServiceRefund::getPlatformAbsorbedAmount)
    };
    for (int i = 0; i < requested.length; i++) {
      if (requested[i] == null || requested[i].compareTo(recorded[i]) != 0) {
        throw new IllegalArgumentException(
            "Reconciliation allocation must match the recorded refund allocation");
      }
    }
  }

  private BigDecimal sumRefundAllocation(
      java.util.function.Function<ServiceRefund, BigDecimal> field) {
    BigDecimal sum = BigDecimal.ZERO;
    for (ServiceRefund refund : payment.getRefunds()) {
      BigDecimal amount = field.apply(refund);
      if (amount == null) {
        throw new IllegalStateException(
            "Legacy refunds must be reconciled individually from external evidence");
      }
      sum = sum.add(amount);
    }
    return sum;
  }

  public boolean isPayoutHeldForRefund() {
    return payout != null && payout.isHeldForRefund();
  }

  public void clearUnpaidPaymentOrder(long orderCode, String method) {
    payment.clearUnpaidGatewayOrder(orderCode, method);
    updatedAt = DemoClock.now();
  }

  public boolean isGatewayOrderExpired(Instant now, java.time.Duration lifetime) {
    return payment.isGatewayOrderExpired(now, lifetime);
  }

  public boolean hasActivePaymentOrder(String method) {
    return payment.hasActiveGatewayOrder(method);
  }

  /** True when the occurrence is unpaid and past its customer payment deadline. */
  public boolean isPaymentOverdue(Instant now) {
    return payment.isPaymentOverdue(now);
  }

  /** True when this occurrence is overdue and has not yet been notified for this overdue window. */
  public boolean needsOverdueNotification(Instant now) {
    return payment.needsOverdueNotification(now);
  }

  /**
   * Tracks the latest processed overdue milestone. Per-recipient keys also protect repeat scans.
   */
  public void markOverdueNotified(Instant notifiedAt) {
    payment.markOverdueNotified(notifiedAt);
    updatedAt = DemoClock.now();
  }

  /** Clears the payment deadline (e.g. after the unpaid gateway order is cancelled). */
  public void clearPaymentDeadline() {
    payment.clearPaymentDeadline();
    updatedAt = DemoClock.now();
  }

  public Instant getPaymentDueAt() {
    return payment.getPaymentDueAt();
  }

  public Instant getPaymentOverdueNotifiedAt() {
    return payment.getPaymentOverdueNotifiedAt();
  }

  private void validatePayment(String reference, BigDecimal amount) {
    if (reference == null || reference.isBlank()) {
      throw new IllegalArgumentException("Payment reference is required");
    }
    if (amount == null) {
      throw new IllegalArgumentException("Payment amount is required");
    }
    if (getReportAcceptedAt() == null) {
      throw new IllegalStateException(
          "Customer must accept the report before payment can be confirmed");
    }
    BigDecimal expectedAmount = getRemainingBalanceDue();
    if (expectedAmount != null && amount.compareTo(expectedAmount) != 0) {
      throw new IllegalArgumentException(
          "Payment amount must match the amount due: " + expectedAmount);
    }
  }

  public boolean isOverduePayoutAdvanceEligible(Instant now) {
    return status == OccurrenceStatus.ASSIGNED
        && getReportAcceptedAt() != null
        && getPaymentStatus() == OccurrencePaymentStatus.PAYMENT_DUE
        && inspectorId != null
        && payout != null
        && payout.getPayoutStatus() != OccurrencePayoutStatus.PAID
        && payout.getAdvanceAmount() == null
        && isPaymentOverdue(now);
  }

  public void confirmOverdueAdvancePayout(
      String reference, String reason, UUID attributedManagerId) {
    if (!isOverduePayoutAdvanceEligible(DemoClock.now())) {
      throw new IllegalStateException(
          "Advance payout requires an accepted, overdue unpaid report with an assigned Inspector");
    }
    BigDecimal netPayout = getRemainingInspectorNetPayout();
    BigDecimal fullTransfer =
        netPayout == null ? null : netPayout.setScale(0, java.math.RoundingMode.HALF_UP);
    payout.confirmOverdueAdvance(fullTransfer, reference, reason, attributedManagerId);
    updatedAt = payout.getPayoutRecordedAt();
  }

  public void recordPayoutAdvance(
      BigDecimal amount, String reference, String reason, UUID managerId) {
    if (status != OccurrenceStatus.ASSIGNED
        || getReportAcceptedAt() == null
        || getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE
        || inspectorId == null
        || payout == null) {
      throw new IllegalStateException(
          "Advance requires an accepted, unpaid report with an assigned Inspector");
    }
    if (!isPaymentOverdue(DemoClock.now())) {
      throw new IllegalStateException(
          "Customer payment must be overdue before recording an Inspector advance");
    }
    BigDecimal netPayout = getRemainingInspectorNetPayout();
    BigDecimal fullTransfer =
        netPayout == null ? null : netPayout.setScale(0, java.math.RoundingMode.HALF_UP);
    payout.recordAdvance(amount, fullTransfer, reference, reason, managerId);
    updatedAt = payout.getAdvanceRecordedAt();
  }

  public BigDecimal getPayoutAdvanceAmount() {
    return payout == null || payout.getAdvanceAmount() == null
        ? BigDecimal.ZERO
        : payout.getAdvanceAmount();
  }

  public BigDecimal getInspectorPayoutTransferDue() {
    if (getPayoutStatus() == OccurrencePayoutStatus.PAID) return BigDecimal.ZERO;
    BigDecimal remaining = getRemainingInspectorNetPayout();
    return remaining == null
        ? null
        : remaining.subtract(getPayoutAdvanceAmount()).max(BigDecimal.ZERO);
  }

  public BigDecimal getPayoutAdvanceRecoveredAmount() {
    return payment.getAdvanceRecoveredAmount() == null
        ? BigDecimal.ZERO
        : payment.getAdvanceRecoveredAmount();
  }

  public void recordPayout(String reference, UUID managerUserId) {
    if (reference == null || reference.isBlank()) {
      throw new IllegalArgumentException("Payout reference is required");
    }
    if (getPayoutStatus() == OccurrencePayoutStatus.PENDING) {
      throw new IllegalStateException("Inspector payout requires an approved inspection report");
    }
    if (inspectorId == null) {
      throw new IllegalStateException("No inspector assigned to receive payout");
    }
    if (payout.getAdvanceReference() != null
        && reference.trim().equalsIgnoreCase(payout.getAdvanceReference())) {
      throw new IllegalArgumentException(
          "Final payout must use a different transfer reference from the advance");
    }
    payout.recordPayout(reference, managerUserId, getRemainingInspectorNetPayout());
    updatedAt = payout.getPayoutRecordedAt();
  }

  public Long getPayoutOrderCode() {
    return payout.getPayoutOrderCode();
  }

  public void assignSepayPayoutOrder(long payoutOrderCode) {
    payout.assignPayoutOrderCode(payoutOrderCode);
    updatedAt = DemoClock.now();
  }

  public void confirmSepayPayout(
      String reference, UUID attributedManagerId, BigDecimal transferAmount) {
    if (reference == null || reference.isBlank()) {
      throw new IllegalArgumentException("Payout reference is required");
    }
    if (getPayoutStatus() == OccurrencePayoutStatus.PENDING) {
      throw new IllegalStateException("Inspector payout requires an approved inspection report");
    }
    if (inspectorId == null) {
      throw new IllegalStateException("No inspector assigned to receive payout");
    }
    payout.confirmSepayWebhookPayout(
        reference, attributedManagerId, getPayoutAdvanceAmount().add(transferAmount));
    updatedAt = payout.getPayoutRecordedAt();
  }

  public void assign(UUID inspectorId, UUID droneId, UUID inspectionId, UUID assignedByUserId) {
    assign(
        inspectorId,
        droneId,
        inspectionId,
        this.plannedStartAt,
        this.plannedEndAt,
        assignedByUserId);
  }

  public void assign(
      UUID inspectorId,
      UUID droneId,
      UUID inspectionId,
      Instant plannedStartAt,
      Instant plannedEndAt,
      UUID assignedByUserId) {
    if (status != OccurrenceStatus.PENDING_ASSIGNMENT) {
      throw new IllegalStateException("Occurrence is not awaiting assignment");
    }
    if (inspectorId == null
        || droneId == null
        || inspectionId == null
        || assignedByUserId == null) {
      throw new IllegalArgumentException("Occurrence assignment is incomplete");
    }
    reschedule(plannedStartAt, plannedEndAt);
    this.inspectorId = inspectorId;
    this.droneId = droneId;
    this.inspectionId = inspectionId;
    this.payout.assignInspector(inspectorId);
    this.lastTimeoutCancelledAt = null;
    this.lastTimeoutInspectorId = null;
    this.status = OccurrenceStatus.ASSIGNED;
    this.updatedAt = DemoClock.now();
  }

  public boolean revertTimeoutToPendingAssignment(UUID timedOutInspectorId, Instant timedOutAt) {
    if (status != OccurrenceStatus.ASSIGNED
        || getPaymentStatus() == OccurrencePaymentStatus.PAID
        || getPayoutStatus() != OccurrencePayoutStatus.PENDING
        || getReportAcceptedAt() != null) {
      return false;
    }
    this.lastTimeoutCancelledAt = timedOutAt != null ? timedOutAt : DemoClock.now();
    this.lastTimeoutInspectorId =
        timedOutInspectorId != null ? timedOutInspectorId : this.inspectorId;
    this.inspectorId = null;
    this.droneId = null;
    this.inspectionId = null;
    this.payout.assignInspector(null);
    this.status = OccurrenceStatus.PENDING_ASSIGNMENT;
    this.updatedAt = this.lastTimeoutCancelledAt;
    return true;
  }

  public void revokeAssignment() {
    if (status != OccurrenceStatus.ASSIGNED
        || getPaymentStatus() == OccurrencePaymentStatus.PAID
        || getPayoutStatus() != OccurrencePayoutStatus.PENDING
        || getReportAcceptedAt() != null) {
      throw new IllegalStateException(
          "Only an unpaid assigned occurrence before settlement/acceptance may be unassigned");
    }
    this.inspectorId = null;
    this.droneId = null;
    this.inspectionId = null;
    this.payout.assignInspector(null);
    this.lastTimeoutCancelledAt = null;
    this.lastTimeoutInspectorId = null;
    this.status = OccurrenceStatus.PENDING_ASSIGNMENT;
    this.updatedAt = DemoClock.now();
  }

  public UUID getId() {
    return id;
  }

  public UUID getRequestId() {
    return requestId;
  }

  public int getOccurrenceIndex() {
    return occurrenceIndex;
  }

  public void reschedule(Instant start, Instant end) {
    if (status != OccurrenceStatus.PENDING_ASSIGNMENT) {
      throw new IllegalStateException("Only pending occurrences may be rescheduled");
    }
    if (start == null || end == null || !end.isAfter(start)) {
      throw new IllegalArgumentException("Occurrence end must be after start");
    }
    plannedStartAt = start;
    plannedEndAt = end;
    updatedAt = DemoClock.now();
  }

  public void syncRescheduleFromInspection(Instant start, Instant end) {
    if (status != OccurrenceStatus.ASSIGNED) {
      return;
    }
    if (start == null || end == null || !end.isAfter(start)) {
      throw new IllegalArgumentException("Occurrence end must be after start");
    }
    this.plannedStartAt = start;
    this.plannedEndAt = end;
    this.updatedAt = DemoClock.now();
  }

  public void syncReassignFromInspection(UUID newInspectorId, UUID newDroneId) {
    if (status != OccurrenceStatus.ASSIGNED) {
      return;
    }
    if (payout.getPayoutStatus() == OccurrencePayoutStatus.PAID
        || getPayoutAdvanceAmount().signum() > 0) {
      throw new IllegalStateException(
          "Cannot reassign occurrence after inspector payout has been recorded");
    }
    if (newInspectorId == null) {
      throw new IllegalArgumentException("Inspector ID is required");
    }
    this.inspectorId = newInspectorId;
    if (newDroneId != null) {
      this.droneId = newDroneId;
    }
    this.payout.assignInspector(newInspectorId);
    this.updatedAt = DemoClock.now();
  }

  public void syncCancelFromInspection() {
    if (status == OccurrenceStatus.CANCELLED) {
      return;
    }
    if (getPaymentStatus() == OccurrencePaymentStatus.PAID || getReportAcceptedAt() != null) {
      throw new IllegalStateException(
          "Cannot cancel an occurrence whose report was accepted or payment was settled");
    }
    this.status = OccurrenceStatus.CANCELLED;
    this.updatedAt = DemoClock.now();
  }

  public Instant getPlannedStartAt() {
    return plannedStartAt;
  }

  public Instant getPlannedEndAt() {
    return plannedEndAt;
  }

  public OccurrenceStatus getStatus() {
    return status;
  }

  public UUID getInspectorId() {
    return inspectorId;
  }

  public UUID getDroneId() {
    return droneId;
  }

  public UUID getInspectionId() {
    return inspectionId;
  }

  public Instant getAssignedAt() {
    return status == OccurrenceStatus.ASSIGNED ? updatedAt : null;
  }

  public Instant getLastTimeoutCancelledAt() {
    return lastTimeoutCancelledAt;
  }

  public UUID getLastTimeoutInspectorId() {
    return lastTimeoutInspectorId;
  }

  public String getCurrency() {
    return "VND";
  }

  public BigDecimal getTotalPrice() {
    return invoice.getTotalPrice();
  }

  public BigDecimal getDepositAllocatedAmount() {
    return depositAllocatedAmount;
  }

  public void allocateDeposit(BigDecimal amount) {
    if (amount != null && amount.signum() < 0) {
      throw new IllegalArgumentException("Allocated deposit must not be negative");
    }
    this.depositAllocatedAmount =
        amount != null ? amount.setScale(2, java.math.RoundingMode.HALF_UP) : null;
    this.updatedAt = DemoClock.now();
  }

  public BigDecimal getCommissionRate() {
    return invoice.getCommissionRate();
  }

  public BigDecimal getCommissionAmount() {
    return invoice.getCommissionAmount();
  }

  public BigDecimal getInspectorNetPayout() {
    return invoice.getInspectorNetPayout();
  }

  public BigDecimal getRemainingInspectorNetPayout() {
    BigDecimal original = getInspectorNetPayout();
    if (original == null) {
      return null;
    }
    BigDecimal reductions = BigDecimal.ZERO;
    for (ServiceRefund refund : payment.getRefunds()) {
      if (refund.getStatus() != ServiceRefund.RefundStatus.COMPLETED) {
        continue;
      }
      BigDecimal reduction = refund.getInspectorPayoutReduction();
      if (reduction == null) {
        if (refund.getStatus() == ServiceRefund.RefundStatus.INITIATED) {
          continue;
        }
        return null;
      }
      reductions = reductions.add(reduction);
    }
    return original.subtract(reductions).setScale(2, java.math.RoundingMode.HALF_UP);
  }

  public Instant getReportAcceptedAt() {
    return invoice.getReportAcceptedAt();
  }

  public UUID getReportAcceptedByUserId() {
    return null;
  }

  public UUID getAcceptedReportVersionId() {
    return null;
  }

  public OccurrencePaymentStatus getPaymentStatus() {
    return payment.getPaymentStatus();
  }

  public String getPaymentReference() {
    return payment.getPaymentReference();
  }

  public BigDecimal getCapturedSettlement() {
    if (getPaymentStatus() != OccurrencePaymentStatus.PAID) return null;
    return payment.getCapturedAmount() != null
        ? payment.getCapturedAmount()
        : getRemainingBalanceDue();
  }

  public String getSettlementStatus() {
    if ("FULL".equals(getRefundStatus())) return "REFUNDED";
    for (var refund : getRefunds()) {
      if (refund.getStatus() == ServiceRefund.RefundStatus.INITIATED)
        return refund.getApprovedAt() != null ? "REFUND_APPROVED" : "REFUND_REQUESTED";
    }
    if ("PARTIAL".equals(getRefundStatus())) return "PARTIALLY_REFUNDED";
    return isPaymentOverdue(DemoClock.now()) ? "OVERDUE" : getPaymentStatus().name();
  }

  public BigDecimal getPaymentAmount() {
    return getPaymentStatus() == OccurrencePaymentStatus.PAID ? getTotalPrice() : null;
  }

  public BigDecimal getRefundedAmount() {
    return payment.getRefundedAmount();
  }

  public String getRefundStatus() {
    return payment.getRefundStatus();
  }

  public java.util.List<ServiceRefund> getRefunds() {
    return payment.getRefunds();
  }

  public UUID getPaymentConfirmedByUserId() {
    return payment.getConfirmedBy();
  }

  public Instant getPaymentConfirmedAt() {
    return payment.getPaymentConfirmedAt();
  }

  public Long getGatewayOrderCode() {
    return payment.getGatewayOrderCode();
  }

  public String getPaymentMethod() {
    return payment.getPaymentMethod();
  }

  public OccurrencePayoutStatus getPayoutStatus() {
    return payout == null ? null : payout.getPayoutStatus();
  }

  public String getPayoutReference() {
    return payout == null ? null : payout.getPayoutReference();
  }

  public BigDecimal getFinalPayoutAmount() {
    return payout == null ? null : payout.getFinalPayoutAmount();
  }

  public UUID getPayoutRecordedByUserId() {
    return payout == null ? null : payout.getPayoutRecordedByUserId();
  }

  public Instant getPayoutRecordedAt() {
    return payout == null ? null : payout.getPayoutRecordedAt();
  }

  public ServiceInvoice getInvoice() {
    return invoice;
  }

  public ServicePayment getPayment() {
    return payment;
  }

  public InspectorPayout getPayout() {
    return payout;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public enum OccurrenceStatus {
    PENDING_ASSIGNMENT,
    ASSIGNED,
    CANCELLED
  }

  public enum OccurrencePaymentStatus {
    PENDING,
    PAYMENT_DUE,
    PAID
  }

  public enum OccurrencePayoutStatus {
    PENDING,
    ELIGIBLE,
    PAID
  }
}
