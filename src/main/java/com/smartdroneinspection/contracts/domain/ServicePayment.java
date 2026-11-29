package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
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

  @Column(name = "payos_order_code", unique = true)
  private Long payosOrderCode;

  @Column(name = "payment_method", length = 30)
  private String paymentMethod;

  @Column(name = "gateway_order_created_at")
  private Instant gatewayOrderCreatedAt;

  public static final BigDecimal DEFAULT_DEPOSIT_RATE = new BigDecimal("30.00");

  @Column(name = "deposit_rate", nullable = false, precision = 5, scale = 2)
  private BigDecimal depositRate = DEFAULT_DEPOSIT_RATE;

  @Column(name = "deposit_amount", precision = 15, scale = 2)
  private BigDecimal depositAmount;

  @Column(name = "balance_amount", precision = 15, scale = 2)
  private BigDecimal balanceAmount;

  @Column(name = "deposit_status", nullable = false, length = 24)
  private String depositStatus = "UNPAID";

  @Column(name = "deposit_order_code", unique = true)
  private Long depositOrderCode;

  @Column(name = "deposit_payment_method", length = 30)
  private String depositPaymentMethod;

  @Column(name = "deposit_payment_reference", length = 255)
  private String depositPaymentReference;

  @Column(name = "deposit_paid_at")
  private Instant depositPaidAt;

  @Column(name = "payment_due_at")
  private Instant paymentDueAt;

  @Column(name = "payment_overdue_notified_at")
  private Instant paymentOverdueNotifiedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected ServicePayment() {}

  ServicePayment(ServiceRequestOccurrence occurrence) {
    this.occurrence = occurrence;
  }

  void initializeDepositSchedule(BigDecimal totalPrice) {
    if (totalPrice == null || totalPrice.signum() <= 0) {
      return;
    }
    BigDecimal rate = depositRate != null ? depositRate : DEFAULT_DEPOSIT_RATE;
    BigDecimal deposit =
        totalPrice
            .multiply(rate)
            .divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
    this.depositRate = rate;
    this.depositAmount = deposit;
    this.balanceAmount = totalPrice.subtract(deposit);
    if (this.depositStatus == null || this.depositStatus.isBlank()) {
      this.depositStatus = "UNPAID";
    }
    this.updatedAt = Instant.now();
  }

  boolean isDepositPaid() {
    return "PAID".equalsIgnoreCase(depositStatus);
  }

  void assignDepositSepayOrder(long orderCode) {
    if (isDepositPaid()) {
      throw new IllegalStateException("Deposit has already been paid");
    }
    this.depositOrderCode = orderCode;
    this.depositPaymentMethod = "SEPAY";
    this.updatedAt = Instant.now();
  }

  void confirmDeposit(String reference, String method, Instant paidAt) {
    if (isDepositPaid()) {
      return;
    }
    this.depositStatus = "PAID";
    this.depositPaymentMethod = method != null && !method.isBlank() ? method : "SEPAY";
    this.depositPaymentReference =
        reference != null && !reference.isBlank() ? reference.trim() : null;
    this.depositPaidAt = paidAt != null ? paidAt : Instant.now();
    this.updatedAt = Instant.now();
  }

  BigDecimal getDepositRate() {
    return depositRate;
  }

  BigDecimal getDepositAmount() {
    return depositAmount;
  }

  BigDecimal getBalanceAmount() {
    return balanceAmount;
  }

  String getDepositStatus() {
    return depositStatus;
  }

  Long getDepositOrderCode() {
    return depositOrderCode;
  }

  String getDepositPaymentMethod() {
    return depositPaymentMethod;
  }

  String getDepositPaymentReference() {
    return depositPaymentReference;
  }

  Instant getDepositPaidAt() {
    return depositPaidAt;
  }

  void paymentDue() {
    if (paymentStatus == OccurrencePaymentStatus.PENDING) {
      paymentStatus = OccurrencePaymentStatus.PAYMENT_DUE;
      updatedAt = Instant.now();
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
      updatedAt = Instant.now();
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
    updatedAt = Instant.now();
  }

  void clearPaymentDeadline() {
    paymentDueAt = null;
    paymentOverdueNotifiedAt = null;
    updatedAt = Instant.now();
  }

  void assignSepayOrder(long orderCode) {
    assignGatewayOrder(orderCode, "SEPAY");
  }

  void assignVnPayOrder(long orderCode) {
    assignGatewayOrder(orderCode, "VNPAY");
  }

  boolean hasActiveGatewayOrder(String method) {
    return paymentStatus == OccurrencePaymentStatus.PAYMENT_DUE
        && payosOrderCode != null
        && payosOrderCode > 0
        && method.equals(paymentMethod);
  }

  private void assignGatewayOrder(long orderCode, String method) {
    if (paymentStatus != OccurrencePaymentStatus.PAYMENT_DUE) {
      throw new IllegalStateException("Payment is not due");
    }
    if (payosOrderCode != null && payosOrderCode > 0) {
      if (payosOrderCode == orderCode && method.equals(paymentMethod)) {
        return;
      }
      throw new IllegalStateException(
          "An active payment order already exists; resolve or cancel it before changing gateway");
    }
    payosOrderCode = orderCode;
    paymentMethod = method;
    gatewayOrderCreatedAt = Instant.now();
    updatedAt = Instant.now();
  }

  void clearUnpaidGatewayOrder(long orderCode, String method) {
    if (paymentStatus != OccurrencePaymentStatus.PAYMENT_DUE
        || payosOrderCode == null
        || payosOrderCode.longValue() != orderCode
        || !method.equalsIgnoreCase(paymentMethod)) {
      throw new IllegalStateException("Only the matching unpaid gateway order may be cleared");
    }
    payosOrderCode = null;
    paymentMethod = null;
    gatewayOrderCreatedAt = null;
    updatedAt = Instant.now();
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
    updatedAt = Instant.now();
    return refund;
  }

  void completeRefund(
      ServiceRefund refund,
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal vatAdjustment,
      BigDecimal tncnAdjustment,
      BigDecimal platformAbsorbedAmount,
      String externalReference,
      UUID actorId,
      BigDecimal totalPrice) {
    if (!refunds.contains(refund))
      throw new IllegalArgumentException("Refund does not belong to this payment");
    refund.completeExternalTransfer(
        inspectorPayoutReduction,
        platformCommissionAdjustment,
        vatAdjustment,
        tncnAdjustment,
        platformAbsorbedAmount,
        externalReference,
        actorId);
    refundedAmount =
        refundedAmount.add(refund.getAmount()).setScale(2, java.math.RoundingMode.HALF_UP);
    refundStatus = refundedAmount.compareTo(totalPrice) == 0 ? "FULL" : "PARTIAL";
    updatedAt = Instant.now();
  }

  void cancelRefund(ServiceRefund refund, String reason, UUID actorId) {
    if (!refunds.contains(refund))
      throw new IllegalArgumentException("Refund does not belong to this payment");
    refund.cancel(reason, actorId);
    updatedAt = Instant.now();
  }

  void reconcileLegacyRefundAllocation(
      ServiceRefund refund,
      BigDecimal inspectorPayoutReduction,
      BigDecimal platformCommissionAdjustment,
      BigDecimal vatAdjustment,
      BigDecimal tncnAdjustment,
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
        vatAdjustment,
        tncnAdjustment,
        platformAbsorbedAmount,
        managerId,
        reconciliationReference,
        note);
    updatedAt = Instant.now();
  }

  private BigDecimal requireNonNegative(BigDecimal value, String label) {
    if (value == null || value.signum() < 0) {
      throw new IllegalArgumentException(label + " must be zero or greater");
    }
    return value.setScale(2, java.math.RoundingMode.HALF_UP);
  }

  void confirm(String reference, String method) {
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
    paymentConfirmedAt = Instant.now();
    paymentDueAt = null;
    paymentOverdueNotifiedAt = null;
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
    return payosOrderCode;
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
