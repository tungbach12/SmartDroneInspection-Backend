package com.smartdroneinspection.assets.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCategoryRequest(
    @NotBlank @Size(max = 64) String code,
    @NotBlank @Size(max = 160) String name,
    @Size(max = 160) String nameVi,
    @Size(max = 2000) String description,
    @Size(max = 2000) String descriptionVi) {

  public CreateCategoryRequest(String code, String name, String description) {
    this(code, name, null, description, null);
  }
}
