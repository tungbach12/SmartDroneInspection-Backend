package com.smartdroneinspection.contracts.domain;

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
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.util.StringUtils;

@Entity
@Table(name = "service_request_deposits")
public class ServiceRequestDeposit {

  @Id
  @Column(name = "request_id")
  private UUID requestId;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "request_id")
  private ServiceRequest request;

  @Column(name = "deposit_rate", nullable = false, precision = 5, scale = 2)
  private BigDecimal depositRate = InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE;

  @Enumerated(EnumType.STRING)
  @Column(name = "deposit_status", nullable = false, length = 24)
  private ServiceRequest.DepositStatus depositStatus = ServiceRequest.DepositStatus.PENDING;

  @Column(name = "deposit_amount", precision = 15, scale = 2)
  private BigDecimal depositAmount;

  @Column(name = "deposit_method", length = 30)
  private String depositMethod;

  @Column(name = "deposit_order_code", unique = true)
  private Long depositOrderCode;

  @Column(name = "deposit_reference", length = 255)
  private String depositReference;

  @Column(name = "deposit_note", length = 500)
  private String depositNote;

  @Column(name = "deposit_confirmed_at")
  private Instant depositConfirmedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = DemoClock.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = DemoClock.now();

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected ServiceRequestDeposit() {}

  ServiceRequestDeposit(ServiceRequest request) {
    this.request = Objects.requireNonNull(request, "Service request is required");
  }

  public UUID getRequestId() {
    return requestId;
  }

  public BigDecimal getDepositRate() {
    return depositRate != null ? depositRate : InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE;
  }

  public ServiceRequest.DepositStatus getDepositStatus() {
    return depositStatus != null ? depositStatus : ServiceRequest.DepositStatus.PENDING;
  }

  public boolean isDepositPaid() {
    return getDepositStatus() == ServiceRequest.DepositStatus.PAID;
  }

  public BigDecimal getDepositAmount() {
    return depositAmount;
  }

  public String getDepositMethod() {
    return depositMethod;
  }

  public Long getDepositOrderCode() {
    return depositOrderCode;
  }

  public String getDepositReference() {
    return depositReference;
  }

  public String getDepositNote() {
    return depositNote;
  }

  public Instant getDepositConfirmedAt() {
    return depositConfirmedAt;
  }

  void initializeDepositTerms(BigDecimal ratePercent, BigDecimal totalContractAmount) {
    if (depositStatus == ServiceRequest.DepositStatus.PAID && depositAmount != null) {
      return;
    }
    BigDecimal resolvedRate =
        ratePercent != null ? ratePercent : InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE;
    if (resolvedRate.compareTo(BigDecimal.ZERO) < 0
        || resolvedRate.compareTo(new BigDecimal("100.00")) > 0) {
      throw new IllegalArgumentException("Deposit rate must be between 0 and 100 percent");
    }
    this.depositRate = resolvedRate.setScale(2, RoundingMode.HALF_UP);
    if (totalContractAmount == null || totalContractAmount.signum() <= 0) {
      this.depositAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    } else {
      this.depositAmount =
          totalContractAmount
              .multiply(this.depositRate)
              .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
              .setScale(2, RoundingMode.HALF_UP);
    }
    if (this.depositAmount.signum() == 0) {
      this.depositStatus = ServiceRequest.DepositStatus.PAID;
      this.depositMethod = "NONE";
      this.depositConfirmedAt = DemoClock.now();
    } else {
      this.depositStatus = ServiceRequest.DepositStatus.PENDING;
    }
    this.updatedAt = DemoClock.now();
  }

  void assignDepositGatewayOrder(long orderCode, String method) {
    if (isDepositPaid()) {
      throw new IllegalStateException("Deposit is already paid");
    }
    if (depositAmount == null || depositAmount.signum() <= 0) {
      throw new IllegalStateException("Deposit amount must be positive");
    }
    if (depositOrderCode != null && depositOrderCode > 0) {
      if (depositOrderCode == orderCode && method.equalsIgnoreCase(depositMethod)) {
        return;
      }
      throw new IllegalStateException(
          "An active deposit order already exists; resolve or cancel it before changing gateway");
    }
    this.depositOrderCode = orderCode;
    this.depositMethod = method;
    this.updatedAt = DemoClock.now();
  }

  void clearUnpaidDepositOrder(long expectedOrderCode, String expectedMethod) {
    if (isDepositPaid()) {
      throw new IllegalStateException("Cannot clear an already paid deposit order");
    }
    if (depositOrderCode == null || depositOrderCode != expectedOrderCode) {
      return;
    }
    if (expectedMethod != null
        && depositMethod != null
        && !expectedMethod.equalsIgnoreCase(depositMethod)) {
      throw new IllegalStateException("Deposit gateway mismatch");
    }
    this.depositOrderCode = null;
    this.depositMethod = null;
    this.updatedAt = DemoClock.now();
  }

  void clearAnyUnpaidDepositOrder() {
    if (isDepositPaid()) {
      throw new IllegalStateException("Cannot clear an already paid deposit");
    }
    this.depositOrderCode = null;
    this.depositMethod = null;
    this.updatedAt = DemoClock.now();
  }

  void confirmOnlineDeposit(String reference, BigDecimal amount, String method) {
    if (isDepositPaid()) {
      return;
    }
    if (!StringUtils.hasText(reference)) {
      throw new IllegalArgumentException("Deposit payment reference is required");
    }
    if (depositAmount == null || amount == null || depositAmount.compareTo(amount) != 0) {
      throw new IllegalArgumentException("Deposit amount mismatch");
    }
    this.depositStatus = ServiceRequest.DepositStatus.PAID;
    this.depositMethod = method;
    this.depositReference = reference.trim();
    this.depositConfirmedAt = DemoClock.now();
    this.updatedAt = this.depositConfirmedAt;
  }
}
