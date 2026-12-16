package com.smartdroneinspection.contracts.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "service_request_quotes")
public class ServiceRequestQuote {

  @Id @GeneratedValue private UUID id;

  @Column(name = "request_id", nullable = false)
  private UUID requestId;

  @Column(name = "first_occurrence_start_at", nullable = false)
  private Instant firstOccurrenceStartAt;

  @Column(name = "first_occurrence_end_at", nullable = false)
  private Instant firstOccurrenceEndAt;

  @Column(name = "price_per_occurrence_vnd", nullable = false, precision = 15, scale = 2)
  private BigDecimal pricePerOccurrenceVnd;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "required_drone_feature_codes", columnDefinition = "jsonb", nullable = false)
  private List<String> requiredDroneFeatureCodes = new ArrayList<>();

  @Column(name = "issued_by_user_id", nullable = false)
  private UUID issuedByUserId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @Column(name = "updated_by_user_id", nullable = false)
  private UUID updatedByUserId;

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected ServiceRequestQuote() {}

  public ServiceRequestQuote(
      UUID requestId,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      UUID issuedByUserId) {
    this(
        requestId,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        pricePerOccurrenceVnd,
        List.of(),
        issuedByUserId);
  }

  public ServiceRequestQuote(
      UUID requestId,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      List<String> requiredDroneFeatureCodes,
      UUID issuedByUserId) {
    validate(
        requestId,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        pricePerOccurrenceVnd,
        issuedByUserId);
    this.requestId = requestId;
    this.firstOccurrenceStartAt = firstOccurrenceStartAt;
    this.firstOccurrenceEndAt = firstOccurrenceEndAt;
    this.pricePerOccurrenceVnd = normalizePrice(pricePerOccurrenceVnd);
    this.requiredDroneFeatureCodes = normalizeFeatures(requiredDroneFeatureCodes);
    this.issuedByUserId = issuedByUserId;
    this.updatedByUserId = issuedByUserId;
  }

  public void revise(
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      UUID editorUserId) {
    revise(
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        pricePerOccurrenceVnd,
        requiredDroneFeatureCodes,
        editorUserId);
  }

  public void revise(
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      List<String> requiredDroneFeatureCodes,
      UUID editorUserId) {
    validate(
        requestId,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        pricePerOccurrenceVnd,
        editorUserId);
    this.firstOccurrenceStartAt = firstOccurrenceStartAt;
    this.firstOccurrenceEndAt = firstOccurrenceEndAt;
    this.pricePerOccurrenceVnd = normalizePrice(pricePerOccurrenceVnd);
    this.requiredDroneFeatureCodes = normalizeFeatures(requiredDroneFeatureCodes);
    this.issuedByUserId = editorUserId;
    this.updatedByUserId = editorUserId;
    this.updatedAt = Instant.now();
  }

  private static void validate(
      UUID requestId,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      UUID editorUserId) {
    if (requestId == null
        || firstOccurrenceStartAt == null
        || firstOccurrenceEndAt == null
        || !firstOccurrenceEndAt.isAfter(firstOccurrenceStartAt)
        || pricePerOccurrenceVnd == null
        || pricePerOccurrenceVnd.signum() <= 0
        || editorUserId == null) {
      throw new IllegalArgumentException("Quote fields are invalid");
    }
  }

  private static List<String> normalizeFeatures(List<String> codes) {
    if (codes == null || codes.isEmpty()) return new ArrayList<>();
    return new ArrayList<>(
        codes.stream()
            .filter(code -> code != null && !code.isBlank())
            .map(code -> code.trim().toUpperCase(Locale.ROOT))
            .distinct()
            .toList());
  }

  public List<String> getRequiredDroneFeatureCodes() {
    return Collections.unmodifiableList(new ArrayList<>(requiredDroneFeatureCodes));
  }

  private static BigDecimal normalizePrice(BigDecimal value) {
    return value.setScale(2, RoundingMode.HALF_UP);
  }

  public BigDecimal getEffectivePrice() {
    return pricePerOccurrenceVnd;
  }

  public UUID getId() {
    return id;
  }

  public UUID getRequestId() {
    return requestId;
  }

  public Instant getFirstOccurrenceStartAt() {
    return firstOccurrenceStartAt;
  }

  public Instant getFirstOccurrenceEndAt() {
    return firstOccurrenceEndAt;
  }

  public UUID getInspectorId() {
    return null;
  }

  public UUID getDroneId() {
    return null;
  }

  public String getCurrency() {
    return "VND";
  }

  public BigDecimal getPricePerOccurrenceVnd() {
    return pricePerOccurrenceVnd;
  }

  public BigDecimal getPricePerOccurrenceUsd() {
    return pricePerOccurrenceVnd;
  }

  public UUID getIssuedByUserId() {
    return issuedByUserId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public long getRowVersion() {
    return rowVersion;
  }
}
