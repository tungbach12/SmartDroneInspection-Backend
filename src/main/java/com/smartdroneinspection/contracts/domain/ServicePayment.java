package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.shared.DemoClock;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "service_payments")
public class ServicePayment {

  @Id
  @Column(name = "occurrence_id")
  private UUID occurrenceId;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "occurrence_id")
  private ServiceRequestOccurrence occurrence;

  @Enumerated(EnumType.STRING)
  @Column(name = "payment_status", nullable = false, length = 24)
  private OccurrencePaymentStatus paymentStatus = OccurrencePaymentStatus.PENDING;

  @Column(name = "refunded_amount", nullable = false, precision = 15, scale = 2)
  private BigDecimal refundedAmount = BigDecimal.ZERO;

  @Column(name = "refund_status", nullable = false, length = 24)
  private String refundStatus = "NONE";

  @OneToMany(
      mappedBy = "payment",
      cascade = jakarta.persistence.CascadeType.ALL,
      orphanRemoval = true)
  private List<ServiceRefund> refunds = new ArrayList<>();

  @Column(name = "payment_reference", length = 255)
  private String paymentReference;

  @Column(name = "payment_confirmed_at")
  private Instant paymentConfirmedAt;

  @Column(name = "gateway_order_code", unique = true)
  private Long gatewayOrderCode;

  @Column(name = "payment_method", length = 30)
  private String paymentMethod;

  @Column(name = "gateway_order_created_at")
  private Instant gatewayOrderCreatedAt;

  public static final BigDecimal DEFAULT_DEPOSIT_RATE = new BigDecimal("30.00");

  @Column(name = "payment_due_at")
  private Instant paymentDueAt;

  @Column(name = "payment_overdue_notified_at")
  private Instant paymentOverdueNotifiedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = DemoClock.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = DemoClock.now();

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected ServicePayment() {}

  ServicePayment(ServiceRequestOccurrence occurrence) {
    this.occurrence = occurrence;
  }

  void paymentDue() {
    if (paymentStatus == OccurrencePaymentStatus.PENDING) {
      paymentStatus = OccurrencePaymentStatus.PAYMENT_DUE;
      updatedAt = DemoClock.now();
    }
  }

  /**
   * Records the deadline by which the customer is expected to settle this occurrence. Called when a
   * gateway checkout order is opened so the overdue warning can fire after the configured window.
   */
  void startPaymentDueWindow(Instant acceptedAt, java.time.Duration dueWindow) {
    if (paymentStatus != OccurrencePaymentStatus.PAYMENT_DUE) {
      throw new IllegalStateException("Only a due payment can carry a payment deadline");
    }
    if (paymentDueAt == null) {
      paymentDueAt = acceptedAt.plus(dueWindow);
      updatedAt = DemoClock.now();
    }
  }

  boolean isPaymentOverdue(Instant now) {
    return paymentStatus == OccurrencePaymentStatus.PAYMENT_DUE
        && paymentDueAt != null
        && now.isAfter(paymentDueAt);
  }

  boolean needsOverdueNotification(Instant now) {
    return isPaymentOverdue(now) && paymentOverdueNotifiedAt == null;
  }

  void markOverdueNotified(Instant notifiedAt) {
    paymentOverdueNotifiedAt = notifiedAt;
    updatedAt = DemoClock.now();
  }

  void clearPaymentDeadline() {
    paymentDueAt = null;
    paymentOverdueNotifiedAt = null;
    updatedAt = DemoClock.now();
  }

  void assignSepayOrder(long orderCode) {
    assignGatewayOrder(orderCode, "SEPAY");
  }

  void assignVnPayOrder(long orderCode) {
    assignGatewayOrder(orderCode, "VNPAY");
  }

  boolean hasActiveGatewayOrder(String method) {
    return paymentStatus == OccurrencePaymentStatus.PAYMENT_DUE
        && gatewayOrderCode != null
        && gatewayOrderCode > 0
        && method.equals(paymentMethod);
  }

  private void assignGatewayOrder(long orderCode, String method) {
    if (paymentStatus != OccurrencePaymentStatus.PAYMENT_DUE) {
      throw new IllegalStateException("Payment is not due");
    }
    if (gatewayOrderCode != null && gatewayOrderCode > 0) {
      if (gatewayOrderCode == orderCode && method.equals(paymentMethod)) {
        return;
      }
      throw new IllegalStateException(
          "An active payment order already exists; resolve or cancel it before changing gateway");
    }
    gatewayOrderCode = orderCode;
    paymentMethod = method;
    gatewayOrderCreatedAt = DemoClock.now();
    updatedAt = DemoClock.now();
  }

  void clearUnpaidGatewayOrder(long orderCode, String method) {
    if (paymentStatus != OccurrencePaymentStatus.PAYMENT_DUE
        || gatewayOrderCode == null
        || gatewayOrderCode.longValue() != orderCode
        || !method.equalsIgnoreCase(paymentMethod)) {
      throw new IllegalStateException("Only the matching unpaid gateway order may be cleared");
    }
    gatewayOrderCode = null;
    paymentMethod = null;
    gatewayOrderCreatedAt = null;
    updatedAt = DemoClock.now();
  }

  /**
   * True when the open gateway order is older than {@code lifetime}. An order without a recorded
   * creation time (legacy rows) is treated as expired.
   */
  boolean isGatewayOrderExpired(Instant now, java.time.Duration lifetime) {
    return gatewayOrderCreatedAt == null || now.isAfter(gatewayOrderCreatedAt.plus(lifetime));
  }

  Instant getGatewayOrderCreatedAt() {
    return gatewayOrderCreatedAt;
  }

  ServiceRefund initiateRefund(
      BigDecimal totalPrice,
      BigDecimal amount,
      String requestReference,
      String reason,
      BigDecimal inspectorReceivableAmount,
      BigDecimal platformAbsorbedPlanAmount,
      UUID managerId,
      boolean payoutAlreadyDisbursed) {
    if (payoutAlreadyDisbursed
        && (refunds.stream()
            .anyMatch(refund -> refund.getStatus() == ServiceRefund.RefundStatus.INITIATED))) {
      throw new IllegalStateException(
          "Complete or cancel the pending refund before starting another");
    }
    if (paymentStatus != OccurrencePaymentStatus.PAID) {
      throw new IllegalStateException("Only a paid occurrence may be refunded");
    }
    if (requestReference == null
        || requestReference.isBlank()
        || reason == null
        || reason.isBlank()) {
      throw new IllegalArgumentException("Refund request reference and reason are required");
    }
    if (amount == null || amount.signum() <= 0 || totalPrice == null) {
      throw new IllegalArgumentException("Refund amount must be positive");
    }
    BigDecimal normalizedAmount = amount.setScale(2, java.math.RoundingMode.HALF_UP);
    BigDecimal pending = getReservedRefundAmount();
    if (refundedAmount.add(pending).add(normalizedAmount).compareTo(totalPrice) > 0) {
      throw new IllegalArgumentException("Cumulative refunds cannot exceed the captured payment");
    }
    if (inspectorReceivableAmount == null
        || inspectorReceivableAmount.signum() < 0
        || platformAbsorbedPlanAmount == null
        || platformAbsorbedPlanAmount.signum() < 0) {
      throw new IllegalArgumentException(
          "Inspector receivable plan and platform absorption must equal the refund amount");
    }
    BigDecimal normalizedReceivable =
        inspectorReceivableAmount.setScale(2, java.math.RoundingMode.HALF_UP);
    BigDecimal normalizedAbsorbed =
        platformAbsorbedPlanAmount.setScale(2, java.math.RoundingMode.HALF_UP);
    if ((payoutAlreadyDisbursed
            && normalizedReceivable.add(normalizedAbsorbed).compareTo(normalizedAmount) != 0)
        || (!payoutAlreadyDisbursed
            && (normalizedReceivable.signum() != 0
                || normalizedAbsorbed.compareTo(normalizedAmount) > 0))) {
      throw new IllegalArgumentException("Refund recovery plan is inconsistent with payout state");
    }
    ServiceRefund refund =
        new ServiceRefund(
            this,
            normalizedAmount,
            requestReference,
            reason,
            normalizedReceivable,
            normalizedAbsorbed,
            managerId);
    refunds.add(refund);
    updatedAt = DemoClock.now();
    return refund;
  }

  void completeRefund(
      ServiceRefund refund,
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal platformAbsorbedAmount,
      String externalReference,
      UUID actorId,
      BigDecimal totalPrice) {
    if (!refunds.contains(refund))
      throw new IllegalArgumentException("Refund does not belong to this payment");
    refund.completeExternalTransfer(
        inspectorPayoutReduction,
        platformCommissionAdjustment,
        platformAbsorbedAmount,
        externalReference,
        actorId);
    refundedAmount =
        refundedAmount.add(refund.getAmount()).setScale(2, java.math.RoundingMode.HALF_UP);
    refundStatus = refundedAmount.compareTo(totalPrice) == 0 ? "FULL" : "PARTIAL";
    updatedAt = DemoClock.now();
  }

  void cancelRefund(ServiceRefund refund, String reason, UUID actorId) {
    if (!refunds.contains(refund))
      throw new IllegalArgumentException("Refund does not belong to this payment");
    refund.cancel(reason, actorId);
    updatedAt = DemoClock.now();
  }

  void reconcileLegacyRefundAllocation(
      ServiceRefund refund,
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal platformAbsorbedAmount,
      UUID managerId,
      String reconciliationReference,
      String note) {
    if (!refunds.contains(refund)
        || refund.getStatus() != ServiceRefund.RefundStatus.COMPLETED
        || !refund.isAllocationMissing()) {
      throw new IllegalStateException(
          "Only an unreconciled completed refund belonging to this payment can be reconciled");
    }
    refund.reconcileAllocation(
        inspectorPayoutReduction,
        platformCommissionAdjustment,
        platformAbsorbedAmount,
        managerId,
        reconciliationReference,
        note);
    updatedAt = DemoClock.now();
  }

  private BigDecimal requireNonNegative(BigDecimal value, String label) {
    if (value == null || value.signum() < 0) {
      throw new IllegalArgumentException(label + " must be zero or greater");
    }
    return value.setScale(2, java.math.RoundingMode.HALF_UP);
  }

  @Column(name = "confirmed_by")
  private UUID confirmedBy;

  @Column(name = "captured_amount", precision = 15, scale = 2)
  private BigDecimal capturedAmount;

  @Column(name = "advance_recovered_at")
  private Instant advanceRecoveredAt;

  @Column(name = "advance_recovered_amount", precision = 15, scale = 2)
  private BigDecimal advanceRecoveredAmount;

  public UUID getConfirmedBy() {
    return confirmedBy;
  }

  public BigDecimal getCapturedAmount() {
    return capturedAmount;
  }

  public Instant getAdvanceRecoveredAt() {
    return advanceRecoveredAt;
  }

  public BigDecimal getAdvanceRecoveredAmount() {
    return advanceRecoveredAmount;
  }

  void confirm(String reference, String method, BigDecimal amount, UUID actor, BigDecimal advance) {
    if (paymentStatus == OccurrencePaymentStatus.PAID) {
      String normalizedMethod = (method != null && !method.isBlank()) ? method : "SEPAY";
      if (reference.trim().equals(paymentReference) && normalizedMethod.equals(paymentMethod)) {
        return;
      }
      throw new IllegalStateException("Payment was already confirmed with different details");
    }
    paymentStatus = OccurrencePaymentStatus.PAID;
    paymentReference = reference.trim();
    paymentMethod = (method != null && !method.isBlank()) ? method : "SEPAY";
    paymentConfirmedAt = DemoClock.now();
    confirmedBy = actor;
    capturedAmount = amount;
    if (advance.signum() > 0) {
      advanceRecoveredAt = paymentConfirmedAt;
      advanceRecoveredAmount = advance;
    }
    updatedAt = paymentConfirmedAt;
  }

  public UUID getOccurrenceId() {
    return occurrenceId;
  }

  public OccurrencePaymentStatus getPaymentStatus() {
    return paymentStatus;
  }

  public String getPaymentReference() {
    return paymentReference;
  }

  public Instant getPaymentConfirmedAt() {
    return paymentConfirmedAt;
  }

  public Instant getPaymentDueAt() {
    return paymentDueAt;
  }

  public Instant getPaymentOverdueNotifiedAt() {
    return paymentOverdueNotifiedAt;
  }

  public Long getGatewayOrderCode() {
    return gatewayOrderCode;
  }

  public String getPaymentMethod() {
    return paymentMethod;
  }

  public BigDecimal getRefundedAmount() {
    return refundedAmount;
  }

  public BigDecimal getReservedRefundAmount() {
    return refunds.stream()
        .filter(r -> r.getStatus() == ServiceRefund.RefundStatus.INITIATED)
        .map(ServiceRefund::getAmount)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  public String getRefundStatus() {
    return refundStatus;
  }

  public List<ServiceRefund> getRefunds() {
    return List.copyOf(refunds);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
