package com.smartdroneinspection.contracts.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Inspection finance terms configured by Admin.
 *
 * <ul>
 *   <li>Platform commission rate (percentage deducted from Customer order total)
 *   <li>Contract deposit rate (percentage of contract total collected upfront upon signing)
 * </ul>
 */
@Entity
@Table(name = "inspection_finance_settings")
public class InspectionFinanceSettings {

  public static final BigDecimal DEFAULT_DEPOSIT_RATE = new BigDecimal("30.00");

  @Id @GeneratedValue private UUID id;

  @Column(name = "commission_rate", precision = 5, scale = 2)
  private BigDecimal commissionRate;

  @Column(name = "deposit_rate", nullable = false, precision = 5, scale = 2)
  private BigDecimal depositRate = DEFAULT_DEPOSIT_RATE;

  @Column(name = "payment_due_days")
  private Integer paymentDueDays;

  @Column(name = "updated_by_user_id")
  private UUID updatedByUserId;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  protected InspectionFinanceSettings() {}

  public InspectionFinanceSettings(BigDecimal commissionRate, UUID updatedByUserId) {
    this(commissionRate, DEFAULT_DEPOSIT_RATE, updatedByUserId);
  }

  public InspectionFinanceSettings(
      BigDecimal commissionRate, BigDecimal depositRate, UUID updatedByUserId) {
    updateRates(commissionRate, depositRate, updatedByUserId);
  }

  public void updateRates(BigDecimal commissionRate, UUID updatedByUserId) {
    updateRates(commissionRate, null, updatedByUserId);
  }

  public void updateRates(BigDecimal commissionRate, BigDecimal depositRate, UUID updatedByUserId) {
    updateTerms(commissionRate, depositRate, null, updatedByUserId);
  }

  public void updateTerms(
      BigDecimal commissionRate,
      BigDecimal depositRate,
      Integer paymentDueDays,
      UUID updatedByUserId) {
    validateRate("commissionRate", commissionRate);
    if (paymentDueDays != null && (paymentDueDays < 1 || paymentDueDays > 365)) {
      throw new IllegalArgumentException("Payment term must be between 1 and 365 days");
    }
    BigDecimal resolvedDepositRate =
        depositRate != null
            ? depositRate
            : (this.depositRate != null ? this.depositRate : DEFAULT_DEPOSIT_RATE);
    validateRate("depositRate", resolvedDepositRate);
    this.commissionRate = commissionRate.setScale(2, java.math.RoundingMode.HALF_UP);
    this.depositRate = resolvedDepositRate.setScale(2, java.math.RoundingMode.HALF_UP);
    if (paymentDueDays != null) {
      this.paymentDueDays = paymentDueDays;
    }
    this.updatedByUserId = updatedByUserId;
    this.updatedAt = Instant.now();
  }

  public boolean isFullyConfigured() {
    return commissionRate != null;
  }

  private static void validateRate(String name, BigDecimal rate) {
    if (rate == null) {
      throw new IllegalArgumentException(name + " is required");
    }
    if (rate.compareTo(BigDecimal.ZERO) < 0 || rate.compareTo(new BigDecimal("100.00")) > 0) {
      throw new IllegalArgumentException(name + " must be between 0 and 100 percent");
    }
  }

  public UUID getId() {
    return id;
  }

  public BigDecimal getCommissionRate() {
    return commissionRate;
  }

  public BigDecimal getDepositRate() {
    return depositRate != null ? depositRate : DEFAULT_DEPOSIT_RATE;
  }

  public Integer getPaymentDueDays() {
    return paymentDueDays;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
