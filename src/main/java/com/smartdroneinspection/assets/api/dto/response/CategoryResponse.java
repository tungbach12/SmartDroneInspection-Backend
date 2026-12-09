package com.smartdroneinspection.assets.api.dto.response;

import java.util.UUID;

public record CategoryResponse(
    UUID id,
    String code,
    String name,
    String nameVi,
    String description,
    String descriptionVi,
    boolean active) {

  public CategoryResponse(UUID id, String code, String name, String description, boolean active) {
    this(id, code, name, null, description, null, active);
  }
}
