package com.smartdroneinspection.contracts.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/** One itemized checkpoint/line-item price inside a ServiceRequestQuote. */
@Entity
@Table(name = "service_request_quote_items")
public class ServiceRequestQuoteItem {

  @Id @GeneratedValue private UUID id;

  @Column(name = "quote_id", nullable = false)
  private UUID quoteId;

  @Column(name = "item_label", nullable = false, length = 200)
  private String itemLabel;

  @Column(name = "unit_price_vnd", nullable = false, precision = 15, scale = 2)
  private BigDecimal unitPriceVnd;

  @Column(name = "quantity", nullable = false)
  private int quantity = 1;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  protected ServiceRequestQuoteItem() {}

  public ServiceRequestQuoteItem(
      UUID quoteId, String itemLabel, BigDecimal unitPriceVnd, int quantity, int sortOrder) {
    if (quoteId == null || itemLabel == null || itemLabel.isBlank()) {
      throw new IllegalArgumentException("Quote item label and quote ID are required");
    }
    if (unitPriceVnd == null || unitPriceVnd.signum() <= 0 || quantity < 1) {
      throw new IllegalArgumentException("Quote item unit price and quantity must be positive");
    }
    this.quoteId = quoteId;
    this.itemLabel = itemLabel.trim();
    this.unitPriceVnd = unitPriceVnd.setScale(2, RoundingMode.HALF_UP);
    this.quantity = quantity;
    this.sortOrder = sortOrder;
  }

  public BigDecimal getLineTotalVnd() {
    return unitPriceVnd.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
  }

  public UUID getId() {
    return id;
  }

  public UUID getQuoteId() {
    return quoteId;
  }

  public String getItemLabel() {
    return itemLabel;
  }

  public BigDecimal getUnitPriceVnd() {
    return unitPriceVnd;
  }

  public int getQuantity() {
    return quantity;
  }

  public int getSortOrder() {
    return sortOrder;
  }
}
