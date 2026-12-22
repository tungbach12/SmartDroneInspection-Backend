package com.smartdroneinspection.contracts.domain;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus;
import com.smartdroneinspection.shared.DemoClock;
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

  @Column(name = "payout_order_code")
  private Long payoutOrderCode;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = DemoClock.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = DemoClock.now();

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  @Column(name = "recipient_bank")
  private String recipientBank;

  @Column(name = "recipient_number")
  private String recipientNumber;

  @Column(name = "recipient_holder")
  private String recipientHolder;

  @Column(name = "transfer_method")
  private String transferMethod;

  public void snapshotRecipient(String bank, String number, String holder, String method) {
    if (payoutStatus == OccurrencePayoutStatus.PAID) return;
    recipientBank = bank;
    recipientNumber = number;
    recipientHolder = holder;
    transferMethod = method;
  }

  public String getRecipientBank() {
    return recipientBank;
  }

  public String getRecipientNumber() {
    return recipientNumber;
  }

  public String getRecipientHolder() {
    return recipientHolder;
  }

  public String getTransferMethod() {
    return transferMethod;
  }

  protected InspectorPayout() {}

  InspectorPayout(ServiceRequestOccurrence occurrence) {
    this.occurrence = occurrence;
  }

  void assignInspector(UUID inspectorId) {
    this.inspectorId = inspectorId;
    updatedAt = DemoClock.now();
  }

  void markEligible() {
    if (payoutStatus == OccurrencePayoutStatus.PENDING) {
      payoutStatus = OccurrencePayoutStatus.ELIGIBLE;
      updatedAt = DemoClock.now();
    }
  }

  void releaseRefundHold() {
    if (payoutStatus == OccurrencePayoutStatus.PAID) return;
    heldForRefund = false;
    if (payoutStatus == OccurrencePayoutStatus.PENDING) {
      payoutStatus = OccurrencePayoutStatus.ELIGIBLE;
    }
    updatedAt = DemoClock.now();
  }

  void recordAdvance(
      BigDecimal amount, BigDecimal available, String reference, String reason, UUID managerId) {
    if (advanceAmount != null
        || payoutStatus == OccurrencePayoutStatus.PAID
        || payoutOrderCode != null) {
      throw new IllegalStateException("Inspector payout does not allow an advance");
    }
    if (amount == null
        || amount.signum() <= 0
        || available == null
        || amount.compareTo(available) != 0) {
      throw new IllegalArgumentException("Advance must equal the full Inspector net payout");
    }
    if (reference == null
        || reference.isBlank()
        || reason == null
        || reason.isBlank()
        || managerId == null) {
      throw new IllegalArgumentException("Advance requires a reference, reason, and Manager");
    }
    advanceAmount = available;
    advanceReference = reference.trim();
    advanceReason = reason.trim();
    advanceRecordedByUserId = managerId;
    advanceRecordedAt = DemoClock.now();
    recordPayout(advanceReference, managerId, available);
  }

  void confirmOverdueAdvance(
      BigDecimal available, String reference, String reason, UUID managerId) {
    if (advanceAmount != null || payoutStatus == OccurrencePayoutStatus.PAID) {
      throw new IllegalStateException("Inspector payout does not allow an advance");
    }
    if (available == null || available.signum() <= 0) {
      throw new IllegalArgumentException("Advance must equal the full Inspector net payout");
    }
    if (reference == null
        || reference.isBlank()
        || reason == null
        || reason.isBlank()
        || managerId == null) {
      throw new IllegalArgumentException("Advance requires a reference, reason, and Manager");
    }
    advanceAmount = available;
    advanceReference = reference.trim();
    advanceReason = reason.trim();
    advanceRecordedByUserId = managerId;
    advanceRecordedAt = DemoClock.now();
    recordPayout(advanceReference, managerId, available);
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
    payoutRecordedAt = DemoClock.now();
    updatedAt = payoutRecordedAt;
  }

  void assignPayoutOrderCode(long orderCode) {
    if (orderCode <= 0) {
      throw new IllegalArgumentException("Payout order code must be positive");
    }
    this.payoutOrderCode = orderCode;
    updatedAt = DemoClock.now();
  }

  void confirmSepayWebhookPayout(
      String reference, UUID attributedManagerId, java.math.BigDecimal originalNetAmount) {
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
    payoutRecordedAt = DemoClock.now();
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
