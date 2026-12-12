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
import java.util.Objects;
import java.util.UUID;

/**
 * Quote preparation input with optional itemized per-checkpoint pricing (`lineItems`). Items may
 * target a specific asset (`assetId`) for per-asset multi-building pricing or omit `assetId` for
 * uniform/shared items.
 */
public record IssueServiceQuoteRequest(
    @NotBlank @Size(max = 4000) String scopeSnapshot,
    @NotNull Instant firstOccurrenceStartAt,
    @NotNull Instant firstOccurrenceEndAt,
    @DecimalMin(value = "0.01") BigDecimal pricePerOccurrenceVnd,
    @DecimalMin(value = "0.01") BigDecimal pricePerOccurrenceUsd,
    List<@NotBlank @Size(max = 64) String> requiredDroneFeatureCodes,
    @Size(max = 50) List<@NotBlank @Size(max = 200) String> inspectionItems,
    @Size(max = 100) List<@Valid QuoteLineItemInput> lineItems) {

  public record QuoteLineItemInput(
      UUID assetId,
      @NotBlank @Size(max = 200) String itemLabel,
      @Size(max = 40) String unitLabel,
      @NotNull @DecimalMin(value = "0.01") BigDecimal unitPriceVnd,
      @Min(1) Integer quantity,
      @Min(0) Integer minPhotos,
      @Min(0) Integer minVideos) {

    public QuoteLineItemInput(
        UUID assetId,
        String itemLabel,
        String unitLabel,
        BigDecimal unitPriceVnd,
        Integer quantity) {
      this(assetId, itemLabel, unitLabel, unitPriceVnd, quantity, null, null);
    }

    public int resolvedMinPhotos() {
      return minPhotos == null ? 0 : minPhotos;
    }

    public int resolvedMinVideos() {
      return minVideos == null ? 0 : minVideos;
    }

    public QuoteLineItemInput(String itemLabel, BigDecimal unitPriceVnd, Integer quantity) {
      this(null, itemLabel, null, unitPriceVnd, quantity);
    }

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
        requiredDroneFeatureCodes == null ? List.of() : List.copyOf(requiredDroneFeatureCodes);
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

  public boolean hasPerAssetLineItems() {
    return lineItems.stream().anyMatch(item -> item.assetId() != null);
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
      return inspectionItems.stream()
          .filter(Objects::nonNull)
          .map(String::trim)
          .filter(s -> !s.isEmpty())
          .distinct()
          .toList();
    }
    if (!lineItems.isEmpty()) {
      if (hasPerAssetLineItems()) {
        return lineItems.stream()
            .filter(i -> i.assetId() != null)
            .map(i -> i.itemLabel().trim())
            .distinct()
            .toList();
      }
      return lineItems.stream().map(i -> i.itemLabel().trim()).distinct().toList();
    }
    return null;
  }
}
