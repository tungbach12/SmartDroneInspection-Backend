package com.smartdroneinspection.assets.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "asset_categories")
public class AssetCategory {

  @Id @GeneratedValue private UUID id;

  @Column(nullable = false, unique = true, length = 64)
  private String code;

  @Column(nullable = false, length = 160)
  private String name;

  @Column(name = "name_vi", length = 160)
  private String nameVi;

  @Column(length = 2000)
  private String description;

  @Column(name = "description_vi", length = 2000)
  private String descriptionVi;

  @Column(nullable = false)
  private boolean active;

  @Version
  @Column(name = "row_version", nullable = false)
  private long rowVersion;

  protected AssetCategory() {}

  public AssetCategory(String code, String name, String description, boolean active) {
    this(code, name, null, description, null, active);
  }

  public AssetCategory(
      String code,
      String name,
      String nameVi,
      String description,
      String descriptionVi,
      boolean active) {
    this.code = normalizeCode(code);
    this.name = name;
    this.nameVi = trimToNull(nameVi);
    this.description = description;
    this.descriptionVi = trimToNull(descriptionVi);
    this.active = active;
  }

  public UUID getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public String getName() {
    return name;
  }

  public String getNameVi() {
    return nameVi;
  }

  public String getDescription() {
    return description;
  }

  public String getDescriptionVi() {
    return descriptionVi;
  }

  public boolean isActive() {
    return active;
  }

  public void update(String newName, String newDescription) {
    update(newName, this.nameVi, newDescription, this.descriptionVi);
  }

  public void update(
      String newName, String newNameVi, String newDescription, String newDescriptionVi) {
    this.name = newName;
    this.nameVi = trimToNull(newNameVi);
    this.description = newDescription;
    this.descriptionVi = trimToNull(newDescriptionVi);
  }

  private static String normalizeCode(String value) {
    return value.trim().toUpperCase(Locale.ROOT);
  }

  private static String trimToNull(String value) {
    if (value == null) return null;
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
