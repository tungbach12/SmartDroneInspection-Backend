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
    List<QuoteLineItemResponse> lineItems) {

  public record QuoteLineItemResponse(
      UUID id, String itemLabel, BigDecimal unitPriceVnd, int quantity, BigDecimal lineTotalVnd) {
    public static QuoteLineItemResponse from(ServiceRequestQuoteItem item) {
      return new QuoteLineItemResponse(
          item.getId(),
          item.getItemLabel(),
          item.getUnitPriceVnd(),
          item.getQuantity(),
          item.getLineTotalVnd());
    }
  }

  public ServiceRequestQuoteResponse {
    requiredDroneFeatureCodes =
        requiredDroneFeatureCodes == null ? List.of() : List.copyOf(requiredDroneFeatureCodes);
    lineItems = lineItems == null ? List.of() : List.copyOf(lineItems);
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
        List.of());
  }

  public static ServiceRequestQuoteResponse from(ServiceRequestQuote quote) {
    return from(quote, List.of());
  }

  public static ServiceRequestQuoteResponse from(
      ServiceRequestQuote quote, List<ServiceRequestQuoteItem> items) {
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
        mapped);
  }
}
