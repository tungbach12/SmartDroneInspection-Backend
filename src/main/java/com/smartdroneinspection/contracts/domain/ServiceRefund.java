package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.shared.DemoClock;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Attributable record of a refund already transferred outside the payment gateway. */
@Entity
@Table(name = "service_refunds")
public class ServiceRefund {

  public enum RefundStatus {
    INITIATED,
    COMPLETED,
    CANCELLED
  }

  @Id @GeneratedValue private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "occurrence_id", nullable = false)
  private ServicePayment payment;

  @Column(name = "amount", nullable = false, precision = 15, scale = 2)
  private BigDecimal amount;

  @Column(name = "inspector_receivable_amount", nullable = false, precision = 15, scale = 2)
  private BigDecimal inspectorReceivableAmount = BigDecimal.ZERO;

  @Column(name = "platform_absorbed_plan_amount", nullable = false, precision = 15, scale = 2)
  private BigDecimal platformAbsorbedPlanAmount = BigDecimal.ZERO;

  @Enumerated(jakarta.persistence.EnumType.STRING)
  @Column(name = "refund_status", nullable = false, length = 24)
  private RefundStatus status = RefundStatus.COMPLETED;

  @Column(name = "request_reference", length = 255)
  private String requestReference;

  @Column(name = "initiated_by_user_id", nullable = false)
  private UUID initiatedByUserId;

  @Column(name = "initiated_at", nullable = false, updatable = false)
  private Instant initiatedAt = DemoClock.now();

  @Column(name = "completed_by_user_id")
  private UUID completedByUserId;

  @Column(name = "completed_at")
  private Instant completedAt;

  @Column(name = "cancelled_by_user_id")
  private UUID cancelledByUserId;

  @Column(name = "cancelled_at")
  private Instant cancelledAt;

  @Column(name = "cancellation_reason", length = 2000)
  private String cancellationReason;

  @Column(name = "inspector_payout_reduction", precision = 15, scale = 2)
  private BigDecimal inspectorPayoutReduction;

  @Column(name = "platform_commission_adjustment", precision = 15, scale = 2)
  private BigDecimal platformCommissionAdjustment;

  @Column(name = "platform_absorbed_amount", precision = 15, scale = 2)
  private BigDecimal platformAbsorbedAmount;

  @Column(name = "refund_reference", length = 255)
  private String reference;

  @Column(name = "reason", nullable = false, length = 2000)
  private String reason;

  @Column(name = "allocation_reconciled_by_user_id")
  private UUID allocationReconciledByUserId;

  @Column(name = "allocation_reconciliation_reference", length = 255)
  private String allocationReconciliationReference;

  @Column(name = "allocation_reconciliation_note", length = 2000)
  private String allocationReconciliationNote;

  @Column(name = "allocation_reconciled_at")
  private Instant allocationReconciledAt;

  @Column(name = "approved_by")
  private UUID approvedBy;

  @Column(name = "approved_at")
  private Instant approvedAt;

  public Instant getApprovedAt() {
    return approvedAt;
  }

  public UUID getApprovedBy() {
    return approvedBy;
  }

  public void approve(UUID managerId) {
    if (status != RefundStatus.INITIATED || approvedAt != null)
      throw new IllegalStateException("Refund not awaiting review");
    approvedBy = managerId;
    approvedAt = DemoClock.now();
  }

  boolean isCustomerFullRefund() {
    return requestReference != null
        && requestReference.startsWith("FULL-")
        && requestReference.length() == 41;
  }

  void setFullRefundPlan(BigDecimal cost) {
    if (status != RefundStatus.INITIATED || inspectorReceivableAmount.signum() != 0)
      throw new IllegalStateException("Invalid full refund");
    platformAbsorbedPlanAmount = cost;
  }

  protected ServiceRefund() {}

  ServiceRefund(
      ServicePayment payment,
      BigDecimal amount,
      String requestReference,
      String reason,
      BigDecimal inspectorReceivableAmount,
      BigDecimal platformAbsorbedPlanAmount,
      UUID actorId) {
    this.payment = payment;
    this.amount = amount.setScale(2, java.math.RoundingMode.HALF_UP);
    this.requestReference = requestReference.trim();
    this.reason = reason.trim();
    this.inspectorReceivableAmount =
        inspectorReceivableAmount.setScale(2, java.math.RoundingMode.HALF_UP);
    this.platformAbsorbedPlanAmount =
        platformAbsorbedPlanAmount.setScale(2, java.math.RoundingMode.HALF_UP);
    this.status = RefundStatus.INITIATED;
    this.initiatedByUserId = actorId;
    this.initiatedAt = DemoClock.now();
  }

  public void completeExternalTransfer(
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal platformAbsorbedAmount,
      String externalReference,
      UUID actorId) {
    if (status != RefundStatus.INITIATED) {
      throw new IllegalStateException("Only an initiated refund can be completed");
    }
    if (actorId == null || externalReference == null || externalReference.isBlank()) {
      throw new IllegalArgumentException(
          "Refund transfer actor and external reference are required");
    }
    this.inspectorPayoutReduction =
        requireNonNegative(inspectorPayoutReduction, "Inspector payout reduction");
    this.platformCommissionAdjustment =
        requireNonNegative(platformCommissionAdjustment, "Platform commission adjustment");
    this.platformAbsorbedAmount =
        requireNonNegative(platformAbsorbedAmount, "Platform absorbed amount");
    BigDecimal allocated =
        this.inspectorPayoutReduction
            .add(this.platformCommissionAdjustment)
            .add(this.platformAbsorbedAmount);
    if (allocated.compareTo(amount) != 0) {
      throw new IllegalArgumentException("Refund allocation must exactly equal the refund amount");
    }
    this.reference = externalReference.trim();
    this.completedByUserId = actorId;
    this.completedAt = DemoClock.now();
    this.status = RefundStatus.COMPLETED;
  }

  public void cancel(String cancellationReason, UUID actorId) {
    if (status != RefundStatus.INITIATED) {
      throw new IllegalStateException("Only an initiated refund can be cancelled");
    }
    if (actorId == null || cancellationReason == null || cancellationReason.isBlank()) {
      throw new IllegalArgumentException("Refund cancellation actor and reason are required");
    }
    this.cancelledByUserId = actorId;
    this.cancelledAt = DemoClock.now();
    this.cancellationReason = cancellationReason.trim();
    this.status = RefundStatus.CANCELLED;
  }

  void syncPostPayoutRecoveryPlan(
      BigDecimal inspectorReceivableAmount, BigDecimal platformAbsorbedPlanAmount) {
    if (status != RefundStatus.INITIATED) {
      throw new IllegalStateException(
          "Post-payout recovery plan sync applies only to an initiated refund");
    }
    if (this.inspectorReceivableAmount.signum() > 0
        || this.platformAbsorbedPlanAmount.signum() > 0) {
      throw new IllegalStateException("Refund recovery plan was already set at initiation");
    }
    this.inspectorReceivableAmount =
        requireNonNegative(inspectorReceivableAmount, "Inspector receivable");
    this.platformAbsorbedPlanAmount =
        requireNonNegative(platformAbsorbedPlanAmount, "Platform absorbed plan");
    if (this.inspectorReceivableAmount.add(this.platformAbsorbedPlanAmount).compareTo(amount) > 0) {
      throw new IllegalArgumentException(
          "Receivable plan and platform absorption cannot exceed the refund amount");
    }
  }

  void setLegacyRecoveryPlan(
      BigDecimal inspectorReceivableAmount, BigDecimal platformAbsorbedPlanAmount) {
    if (status != RefundStatus.COMPLETED || !isAllocationMissing()) {
      throw new IllegalStateException(
          "Recovery plan applies only to an unreconciled completed legacy refund");
    }
    this.inspectorReceivableAmount =
        requireNonNegative(inspectorReceivableAmount, "Inspector receivable");
    this.platformAbsorbedPlanAmount =
        requireNonNegative(platformAbsorbedPlanAmount, "Platform absorbed plan");
    if (this.inspectorReceivableAmount.add(this.platformAbsorbedPlanAmount).compareTo(amount) > 0) {
      throw new IllegalArgumentException(
          "Legacy receivable plan and platform absorption cannot exceed the refund amount");
    }
  }

  private BigDecimal requireNonNegative(BigDecimal value, String label) {
    if (value == null || value.signum() < 0)
      throw new IllegalArgumentException(label + " must be non-negative");
    return value.setScale(2, java.math.RoundingMode.HALF_UP);
  }

  void reconcileAllocation(
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal platformAbsorbedAmount,
      UUID managerId,
      String reference,
      String note) {
    if (this.inspectorPayoutReduction != null
        || inspectorPayoutReduction == null
        || platformCommissionAdjustment == null
        || platformAbsorbedAmount == null
        || managerId == null
        || reference == null
        || reference.isBlank()
        || note == null
        || note.isBlank()) {
      throw new IllegalStateException("Refund allocation is already reconciled or incomplete");
    }
    BigDecimal normalizedInspectorReduction =
        requireNonNegative(inspectorPayoutReduction, "Inspector payout reduction");
    BigDecimal normalizedCommission =
        requireNonNegative(platformCommissionAdjustment, "Platform commission adjustment");
    BigDecimal normalizedPlatform =
        requireNonNegative(platformAbsorbedAmount, "Platform absorbed amount");
    BigDecimal total =
        normalizedInspectorReduction.add(normalizedCommission).add(normalizedPlatform);
    if (total.compareTo(amount) != 0) {
      throw new IllegalArgumentException("Refund allocation must exactly equal the refund amount");
    }
    this.inspectorPayoutReduction = normalizedInspectorReduction;
    this.platformCommissionAdjustment = normalizedCommission;
    this.platformAbsorbedAmount = normalizedPlatform;
    this.allocationReconciledByUserId = managerId;
    this.allocationReconciliationReference = reference.trim();
    this.allocationReconciliationNote = note.trim();
    this.allocationReconciledAt = DemoClock.now();
  }

  boolean isAllocationMissing() {
    return inspectorPayoutReduction == null;
  }

  void attributeTo(UUID managerId) {
    if (managerId == null) {
      throw new IllegalArgumentException("Refund recorder is required");
    }
    initiatedByUserId = managerId;
  }

  public UUID getId() {
    return id;
  }

  public BigDecimal getInspectorReceivableAmount() {
    return inspectorReceivableAmount;
  }

  public BigDecimal getPlatformAbsorbedPlanAmount() {
    return platformAbsorbedPlanAmount;
  }

  public RefundStatus getStatus() {
    return status;
  }

  public String getRequestReference() {
    return requestReference;
  }

  public UUID getInitiatedByUserId() {
    return initiatedByUserId;
  }

  public Instant getInitiatedAt() {
    return initiatedAt;
  }

  public UUID getCompletedByUserId() {
    return completedByUserId;
  }

  public Instant getCompletedAt() {
    return completedAt;
  }

  public UUID getCancelledByUserId() {
    return cancelledByUserId;
  }

  public Instant getCancelledAt() {
    return cancelledAt;
  }

  public String getCancellationReason() {
    return cancellationReason;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public UUID getAllocationReconciledByUserId() {
    return allocationReconciledByUserId;
  }

  public String getAllocationReconciliationReference() {
    return allocationReconciliationReference;
  }

  public String getAllocationReconciliationNote() {
    return allocationReconciliationNote;
  }

  public Instant getAllocationReconciledAt() {
    return allocationReconciledAt;
  }

  public BigDecimal getInspectorPayoutReduction() {
    return inspectorPayoutReduction;
  }

  public BigDecimal getPlatformCommissionAdjustment() {
    return platformCommissionAdjustment;
  }

  public BigDecimal getPlatformAbsorbedAmount() {
    return platformAbsorbedAmount;
  }

  public String getReference() {
    return reference;
  }

  public String getReason() {
    return reason;
  }

  public UUID getRecordedByUserId() {
    return initiatedByUserId;
  }

  public Instant getRecordedAt() {
    return initiatedAt;
  }
}
