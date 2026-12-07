package com.smartdroneinspection.assets.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inspection_items")
public class InspectionItem {

  @Id @GeneratedValue private UUID id;

  @Column(name = "category_id", nullable = false)
  private UUID categoryId;

  @Column(nullable = false, length = 300)
  private String label;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "default_unit_price_vnd", precision = 15, scale = 2)
  private BigDecimal defaultUnitPriceVnd;

  @Column(nullable = false)
  private boolean active;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected InspectionItem() {}

  public InspectionItem(UUID categoryId, String label, int sortOrder, boolean active) {
    this(categoryId, label, sortOrder, active, null);
  }

  public InspectionItem(
      UUID categoryId,
      String label,
      int sortOrder,
      boolean active,
      BigDecimal defaultUnitPriceVnd) {
    this.categoryId = categoryId;
    this.label = label.trim();
    this.sortOrder = sortOrder;
    this.active = active;
    this.defaultUnitPriceVnd = defaultUnitPriceVnd;
    this.createdAt = Instant.now();
    this.updatedAt = this.createdAt;
  }

  public UUID getId() {
    return id;
  }

  public UUID getCategoryId() {
    return categoryId;
  }

  public String getLabel() {
    return label;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public BigDecimal getDefaultUnitPriceVnd() {
    return defaultUnitPriceVnd;
  }

  public boolean isActive() {
    return active;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void update(String newLabel, Integer newSortOrder, Boolean newActive) {
    update(newLabel, newSortOrder, newActive, null, false);
  }

  public void update(
      String newLabel,
      Integer newSortOrder,
      Boolean newActive,
      BigDecimal newDefaultUnitPriceVnd,
      boolean clearDefaultUnitPrice) {
    if (newLabel != null && !newLabel.isBlank()) {
      this.label = newLabel.trim();
    }
    if (newSortOrder != null) {
      this.sortOrder = newSortOrder;
    }
    if (newActive != null) {
      this.active = newActive;
    }
    if (clearDefaultUnitPrice) {
      this.defaultUnitPriceVnd = null;
    } else if (newDefaultUnitPriceVnd != null) {
      this.defaultUnitPriceVnd = newDefaultUnitPriceVnd;
    }
    this.updatedAt = Instant.now();
  }
}
