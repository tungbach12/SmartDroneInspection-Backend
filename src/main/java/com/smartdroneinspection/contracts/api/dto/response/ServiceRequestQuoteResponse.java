package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuoteItem;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ServiceRequestQuoteResponse(
    UUID id,
    String scopeSnapshot,
    Instant firstOccurrenceStartAt,
    Instant firstOccurrenceEndAt,
    /** Legacy Inspector recorded on quotes issued before assignment moved to dispatch. */
    UUID inspectorId,
    /** Legacy drone recorded on quotes issued before assignment moved to dispatch. */
    UUID droneId,
    String currency,
    BigDecimal pricePerOccurrenceVnd,
    BigDecimal pricePerOccurrenceUsd,
    UUID issuedByUserId,
    Instant createdAt,
    Instant updatedAt,
    UUID updatedByUserId,
    long rowVersion,
    List<String> requiredDroneFeatureCodes,
    List<QuoteLineItemResponse> lineItems,
    BigDecimal cycleTotalVnd,
    boolean perAssetPricing,
    List<AssetQuoteBreakdownResponse> assetBreakdowns) {

  public record QuoteLineItemResponse(
      UUID id,
      UUID assetId,
      String itemLabel,
      String unitLabel,
      BigDecimal unitPriceVnd,
      int quantity,
      BigDecimal lineTotalVnd,
      int minPhotos,
      int minVideos) {
    public QuoteLineItemResponse(
        UUID id,
        UUID assetId,
        String itemLabel,
        String unitLabel,
        BigDecimal unitPriceVnd,
        int quantity,
        BigDecimal lineTotalVnd) {
      this(id, assetId, itemLabel, unitLabel, unitPriceVnd, quantity, lineTotalVnd, 0, 0);
    }

    public QuoteLineItemResponse(
        UUID id, String itemLabel, BigDecimal unitPriceVnd, int quantity, BigDecimal lineTotalVnd) {
      this(id, null, itemLabel, null, unitPriceVnd, quantity, lineTotalVnd);
    }

    public static QuoteLineItemResponse from(ServiceRequestQuoteItem item) {
      return new QuoteLineItemResponse(
          item.getId(),
          item.getAssetId(),
          item.getItemLabel(),
          item.getUnitLabel(),
          item.getUnitPriceVnd(),
          item.getQuantity(),
          item.getLineTotalVnd(),
          item.getMinPhotos(),
          item.getMinVideos());
    }
  }

  public record AssetQuoteBreakdownResponse(
      UUID assetId,
      String assetName,
      String assetCode,
      BigDecimal itemsSubtotalVnd,
      BigDecimal sharedAllocatedVnd,
      BigDecimal totalVnd,
      int itemCount) {}

  public ServiceRequestQuoteResponse {
    requiredDroneFeatureCodes =
        requiredDroneFeatureCodes == null ? List.of() : List.copyOf(requiredDroneFeatureCodes);
    lineItems = lineItems == null ? List.of() : List.copyOf(lineItems);
    assetBreakdowns = assetBreakdowns == null ? List.of() : List.copyOf(assetBreakdowns);
  }

  public ServiceRequestQuoteResponse(
      UUID id,
      String scopeSnapshot,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      UUID inspectorId,
      UUID droneId,
      String currency,
      BigDecimal pricePerOccurrenceVnd,
      BigDecimal pricePerOccurrenceUsd,
      UUID issuedByUserId,
      Instant createdAt,
      Instant updatedAt,
      UUID updatedByUserId,
      long rowVersion,
      List<String> requiredDroneFeatureCodes) {
    this(
        id,
        scopeSnapshot,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        inspectorId,
        droneId,
        currency,
        pricePerOccurrenceVnd,
        pricePerOccurrenceUsd,
        issuedByUserId,
        createdAt,
        updatedAt,
        updatedByUserId,
        rowVersion,
        requiredDroneFeatureCodes,
        List.of(),
        pricePerOccurrenceVnd,
        false,
        List.of());
  }

  public ServiceRequestQuoteResponse(
      UUID id,
      String scopeSnapshot,
      Instant firstOccurrenceStartAt,
      Instant firstOccurrenceEndAt,
      UUID inspectorId,
      UUID droneId,
      String currency,
      BigDecimal pricePerOccurrenceVnd,
      BigDecimal pricePerOccurrenceUsd,
      UUID issuedByUserId,
      Instant createdAt,
      Instant updatedAt,
      UUID updatedByUserId,
      long rowVersion,
      List<String> requiredDroneFeatureCodes,
      List<QuoteLineItemResponse> lineItems) {
    this(
        id,
        scopeSnapshot,
        firstOccurrenceStartAt,
        firstOccurrenceEndAt,
        inspectorId,
        droneId,
        currency,
        pricePerOccurrenceVnd,
        pricePerOccurrenceUsd,
        issuedByUserId,
        createdAt,
        updatedAt,
        updatedByUserId,
        rowVersion,
        requiredDroneFeatureCodes,
        lineItems,
        pricePerOccurrenceVnd,
        false,
        List.of());
  }

  public static ServiceRequestQuoteResponse from(ServiceRequestQuote quote) {
    return from(quote, List.of());
  }

  public static ServiceRequestQuoteResponse from(
      ServiceRequestQuote quote, List<ServiceRequestQuoteItem> items) {
    return from(quote, items, quote.getPricePerOccurrenceVnd(), false, List.of());
  }

  public static ServiceRequestQuoteResponse from(
      ServiceRequestQuote quote,
      List<ServiceRequestQuoteItem> items,
      BigDecimal cycleTotalVnd,
      boolean perAssetPricing,
      List<AssetQuoteBreakdownResponse> assetBreakdowns) {
    List<QuoteLineItemResponse> mapped =
        items == null ? List.of() : items.stream().map(QuoteLineItemResponse::from).toList();
    return new ServiceRequestQuoteResponse(
        quote.getId(),
        quote.getScopeSnapshot(),
        quote.getFirstOccurrenceStartAt(),
        quote.getFirstOccurrenceEndAt(),
        quote.getInspectorId(),
        quote.getDroneId(),
        quote.getCurrency(),
        quote.getPricePerOccurrenceVnd(),
        quote.getPricePerOccurrenceUsd(),
        quote.getIssuedByUserId(),
        quote.getCreatedAt(),
        quote.getUpdatedAt(),
        quote.getUpdatedByUserId(),
        quote.getRowVersion(),
        quote.getRequiredDroneFeatureCodes(),
        mapped,
        cycleTotalVnd,
        perAssetPricing,
        assetBreakdowns);
  }
}
