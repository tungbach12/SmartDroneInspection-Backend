package com.smartdroneinspection.contracts.api.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Quote preparation input with optional itemized per-checkpoint pricing (`lineItems`) whose sum
 * becomes the authoritative per-occurrence price.
 */
public record IssueServiceQuoteRequest(
    @NotBlank @Size(max = 4000) String scopeSnapshot,
    @NotNull Instant firstOccurrenceStartAt,
    @NotNull Instant firstOccurrenceEndAt,
    @DecimalMin(value = "0.01") BigDecimal pricePerOccurrenceVnd,
    @DecimalMin(value = "0.01") BigDecimal pricePerOccurrenceUsd,
    List<@NotBlank @Size(max = 64) String> requiredDroneFeatureCodes,
    @Size(max = 50) List<@NotBlank @Size(max = 200) String> inspectionItems,
    @Size(max = 50) List<@Valid QuoteLineItemInput> lineItems) {

  public record QuoteLineItemInput(
      @NotBlank @Size(max = 200) String itemLabel,
      @NotNull @DecimalMin(value = "0.01") BigDecimal unitPriceVnd,
      @Min(1) Integer quantity) {

    public int resolvedQuantity() {
      return quantity != null && quantity >= 1 ? quantity : 1;
    }

    public BigDecimal lineTotalVnd() {
      return unitPriceVnd
          .multiply(BigDecimal.valueOf(resolvedQuantity()))
          .setScale(2, RoundingMode.HALF_UP);
    }
  }

  public IssueServiceQuoteRequest {
    requiredDroneFeatureCodes =
        requiredDroneFeatureCodes == null
            ? List.of()
            : Collections.unmodifiableList(new ArrayList<>(requiredDroneFeatureCodes));
    inspectionItems =
        inspectionItems == null
            ? null
            : Collections.unmodifiableList(new ArrayList<>(inspectionItems));
    lineItems =
        lineItems == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(lineItems));
    boolean hasLineItems = !lineItems.isEmpty();
    if (!hasLineItems
        && (pricePerOccurrenceVnd == null || pricePerOccurrenceVnd.signum() <= 0)
        && (pricePerOccurrenceUsd == null || pricePerOccurrenceUsd.signum() <= 0)) {
      throw new IllegalArgumentException(
          "A valid positive price per occurrence or quote line items must be provided");
    }
  }

  public IssueServiceQuoteRequest(
      String scopeSnapshot,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceUsd) {
    this(scopeSnapshot, firstOccurrenceStartAt, firstOccurrenceEndAt, null, pricePerOccurrenceUsd);
  }

  public IssueServiceQuoteRequest(
      String scopeSnapshot,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      BigDecimal pricePerOccurrenceUsd) {
    this(
        scopeSnapshot,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        pricePerOccurrenceVnd,
        pricePerOccurrenceUsd,
        List.of(),
        null,
        null);
  }

  public IssueServiceQuoteRequest(
      String scopeSnapshot,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      BigDecimal pricePerOccurrenceUsd,
      List<String> requiredDroneFeatureCodes) {
    this(
        scopeSnapshot,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        pricePerOccurrenceVnd,
        pricePerOccurrenceUsd,
        requiredDroneFeatureCodes,
        null,
        null);
  }

  public IssueServiceQuoteRequest(
      String scopeSnapshot,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      BigDecimal pricePerOccurrenceVnd,
      BigDecimal pricePerOccurrenceUsd,
      List<String> requiredDroneFeatureCodes,
      List<String> inspectionItems) {
    this(
        scopeSnapshot,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        pricePerOccurrenceVnd,
        pricePerOccurrenceUsd,
        requiredDroneFeatureCodes,
        inspectionItems,
        null);
  }

  public String resolvedCurrency() {
    return !lineItems.isEmpty() || pricePerOccurrenceVnd != null ? "VND" : "USD";
  }

  public BigDecimal resolvedPrice() {
    if (!lineItems.isEmpty()) {
      return lineItems.stream()
          .map(QuoteLineItemInput::lineTotalVnd)
          .reduce(BigDecimal.ZERO, BigDecimal::add)
          .setScale(2, RoundingMode.HALF_UP);
    }
    return pricePerOccurrenceVnd != null ? pricePerOccurrenceVnd : pricePerOccurrenceUsd;
  }

  public List<String> resolvedInspectionItems() {
    if (inspectionItems != null) {
      return inspectionItems;
    }
    if (!lineItems.isEmpty()) {
      return lineItems.stream().map(i -> i.itemLabel().trim()).toList();
    }
    return null;
  }
}
