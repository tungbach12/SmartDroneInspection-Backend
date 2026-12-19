package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inspector_payouts")
public class InspectorPayout {

  @Id
  @Column(name = "occurrence_id")
  private UUID occurrenceId;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "occurrence_id")
  private ServiceRequestOccurrence occurrence;

  @Column(name = "inspector_id")
  private UUID inspectorId;

  @Enumerated(EnumType.STRING)
  @Column(name = "payout_status", nullable = false, length = 24)
  private OccurrencePayoutStatus payoutStatus = OccurrencePayoutStatus.PENDING;

  @Column(name = "payout_reference", length = 255)
  private String payoutReference;

  @Column(name = "payout_recorded_at")
  private Instant payoutRecordedAt;

  @Column(name = "payout_held_for_refund", nullable = false)
  private boolean heldForRefund;

  @Column(name = "payout_recorded_by_user_id")
  private UUID payoutRecordedByUserId;

  @Column(name = "final_payout_amount", precision = 15, scale = 2)
  private java.math.BigDecimal finalPayoutAmount;

  @Column(name = "advance_amount", precision = 15, scale = 2)
  private BigDecimal advanceAmount;

  @Column(name = "advance_reference", length = 255)
  private String advanceReference;

  @Column(name = "advance_reason", length = 500)
  private String advanceReason;

  @Column(name = "advance_recorded_at")
  private Instant advanceRecordedAt;

  @Column(name = "advance_recorded_by_user_id")
  private UUID advanceRecordedByUserId;

  @Column(name = "advance_reservation_id")
  private UUID advanceReservationId;

  @Column(name = "advance_reserved_amount", precision = 15, scale = 2)
  private BigDecimal advanceReservedAmount;

  @Column(name = "payout_order_code")
  private Long payoutOrderCode;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected InspectorPayout() {}

  InspectorPayout(ServiceRequestOccurrence occurrence) {
    this.occurrence = occurrence;
  }

  void assignInspector(UUID inspectorId) {
    this.inspectorId = inspectorId;
    updatedAt = Instant.now();
  }

  void markEligible() {
    if (payoutStatus == OccurrencePayoutStatus.PENDING) {
      payoutStatus = OccurrencePayoutStatus.ELIGIBLE;
      updatedAt = Instant.now();
    }
  }

  void releaseRefundHold() {
    if (payoutStatus == OccurrencePayoutStatus.PAID) return;
    heldForRefund = false;
    if (payoutStatus == OccurrencePayoutStatus.PENDING) {
      payoutStatus = OccurrencePayoutStatus.ELIGIBLE;
    }
    updatedAt = Instant.now();
  }

  void holdForRefund() {
    if (heldForRefund) {
      throw new IllegalStateException("Existing refund allocation must be reconciled first");
    }
    heldForRefund = true;
    if (payoutStatus == OccurrencePayoutStatus.ELIGIBLE) {
      payoutStatus = OccurrencePayoutStatus.PENDING;
    }
    updatedAt = Instant.now();
  }

  void reserveAdvance(BigDecimal available) {
    if (advanceReservationId != null
        || advanceAmount != null
        || heldForRefund
        || payoutStatus == OccurrencePayoutStatus.PAID
        || payoutOrderCode != null) {
      throw new IllegalStateException("Inspector payout does not allow an advance");
    }
    if (available == null || available.signum() <= 0) {
      throw new IllegalStateException("No Inspector payout is available to reserve");
    }
    advanceReservationId = UUID.randomUUID();
    advanceReservedAmount = available;
    updatedAt = Instant.now();
  }

  void cancelAdvanceReservation(UUID reservationId) {
    requireAdvanceReservation(reservationId);
    clearAdvanceReservation();
    updatedAt = Instant.now();
  }

  private void requireAdvanceReservation(UUID reservationId) {
    if (advanceReservationId == null || !advanceReservationId.equals(reservationId)) {
      throw new IllegalStateException("An active Inspector advance reservation is required");
    }
  }

  private void clearAdvanceReservation() {
    advanceReservationId = null;
    advanceReservedAmount = null;
  }

  void recordAdvance(
      UUID reservationId, BigDecimal amount, String reference, String reason, UUID managerId) {
    requireAdvanceReservation(reservationId);
    if (heldForRefund || payoutStatus == OccurrencePayoutStatus.PAID || payoutOrderCode != null) {
      throw new IllegalStateException("Inspector payout does not allow an advance");
    }
    if (amount == null || amount.compareTo(advanceReservedAmount) != 0) {
      throw new IllegalArgumentException("Advance must equal the full Inspector net payout");
    }
    if (reference == null
        || reference.isBlank()
        || reason == null
        || reason.isBlank()
        || managerId == null) {
      throw new IllegalArgumentException("Advance requires a reference, reason, and Manager");
    }
    advanceAmount = advanceReservedAmount;
    advanceReference = reference.trim();
    advanceReason = reason.trim();
    advanceRecordedByUserId = managerId;
    advanceRecordedAt = Instant.now();
    clearAdvanceReservation();
    recordPayout(advanceReference, managerId, advanceAmount);
  }

  public UUID getAdvanceReservationId() {
    return advanceReservationId;
  }

  public BigDecimal getAdvanceReservedAmount() {
    return advanceReservedAmount;
  }

  void requireNoAdvanceReservation() {
    if (advanceReservationId != null) {
      throw new IllegalStateException("Resolve the reserved Inspector advance first");
    }
  }

  public BigDecimal getAdvanceAmount() {
    return advanceAmount;
  }

  public String getAdvanceReference() {
    return advanceReference;
  }

  public String getAdvanceReason() {
    return advanceReason;
  }

  public Instant getAdvanceRecordedAt() {
    return advanceRecordedAt;
  }

  public UUID getAdvanceRecordedByUserId() {
    return advanceRecordedByUserId;
  }

  void recordPayout(String reference, UUID managerId, java.math.BigDecimal originalNetAmount) {
    requireNoAdvanceReservation();
    if (heldForRefund) {
      throw new IllegalStateException("Inspector payout is held pending refund reconciliation");
    }
    if (managerId == null) {
      throw new IllegalArgumentException("Payout recorder is required");
    }
    if (payoutStatus == OccurrencePayoutStatus.PAID) {
      if (reference.trim().equals(payoutReference)) {
        return;
      }
      throw new IllegalStateException(
          "Payout was already recorded with reference " + payoutReference);
    }
    payoutStatus = OccurrencePayoutStatus.PAID;
    finalPayoutAmount = originalNetAmount;
    payoutReference = reference.trim();
    payoutRecordedByUserId = managerId;
    payoutRecordedAt = Instant.now();
    updatedAt = payoutRecordedAt;
  }

  void assignPayoutOrderCode(long orderCode) {
    requireNoAdvanceReservation();
    if (orderCode <= 0) {
      throw new IllegalArgumentException("Payout order code must be positive");
    }
    this.payoutOrderCode = orderCode;
    updatedAt = Instant.now();
  }

  void confirmSepayWebhookPayout(
      String reference, UUID attributedManagerId, java.math.BigDecimal originalNetAmount) {
    requireNoAdvanceReservation();
    if (heldForRefund) {
      throw new IllegalStateException("Inspector payout is held pending refund reconciliation");
    }
    if (payoutStatus == OccurrencePayoutStatus.PAID) {
      if (reference.trim().equals(payoutReference)) {
        return;
      }
      throw new IllegalStateException(
          "Payout was already recorded with reference " + payoutReference);
    }
    payoutStatus = OccurrencePayoutStatus.PAID;
    finalPayoutAmount = originalNetAmount;
    payoutReference = reference.trim();
    payoutRecordedByUserId = attributedManagerId;
    payoutRecordedAt = Instant.now();
    updatedAt = payoutRecordedAt;
  }

  boolean isHeldForRefund() {
    return heldForRefund;
  }

  public boolean getHeldForRefund() {
    return heldForRefund;
  }

  public UUID getOccurrenceId() {
    return occurrenceId;
  }

  public UUID getInspectorId() {
    return inspectorId;
  }

  public OccurrencePayoutStatus getPayoutStatus() {
    return payoutStatus;
  }

  public String getPayoutReference() {
    return payoutReference;
  }

  public Instant getPayoutRecordedAt() {
    return payoutRecordedAt;
  }

  public java.math.BigDecimal getFinalPayoutAmount() {
    return finalPayoutAmount;
  }

  public UUID getPayoutRecordedByUserId() {
    return payoutRecordedByUserId;
  }

  public Long getPayoutOrderCode() {
    return payoutOrderCode;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
