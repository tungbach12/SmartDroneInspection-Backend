package com.smartdroneinspection.assets.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

public record CreateChecklistTemplateRequest(
    @NotBlank @Size(max = 32) String templateType,
    UUID categoryId,
    @Size(max = 64) String category,
    @NotBlank @Size(max = 300) String label,
    @Size(max = 300) String labelVi,
    @Size(max = 1000) String details,
    @Size(max = 1000) String detailsVi,
    @Size(max = 120) String referenceThreshold,
    Boolean safetyCritical,
    Integer sortOrder,
    Boolean required,
    @DecimalMin("0") BigDecimal defaultUnitPriceVnd,
    @Size(max = 32) String defaultUnitBasis,
    @jakarta.validation.constraints.Min(0) Integer defaultMinPhotos,
    @jakarta.validation.constraints.Min(0) Integer defaultMinVideos) {

  public CreateChecklistTemplateRequest(
      String templateType,
      UUID categoryId,
      String category,
      String label,
      String labelVi,
      String details,
      String detailsVi,
      String referenceThreshold,
      Boolean safetyCritical,
      Integer sortOrder,
      Boolean required,
      BigDecimal defaultUnitPriceVnd,
      String defaultUnitBasis) {
    this(
        templateType,
        categoryId,
        category,
        label,
        labelVi,
        details,
        detailsVi,
        referenceThreshold,
        safetyCritical,
        sortOrder,
        required,
        defaultUnitPriceVnd,
        defaultUnitBasis,
        null,
        null);
  }

  public CreateChecklistTemplateRequest(
      String templateType, UUID categoryId, String label, Integer sortOrder, Boolean required) {
    this(
        templateType,
        categoryId,
        null,
        label,
        null,
        null,
        null,
        null,
        null,
        sortOrder,
        required,
        null,
        null);
  }

  public CreateChecklistTemplateRequest(
      String templateType,
      UUID categoryId,
      String category,
      String label,
      String labelVi,
      String details,
      String detailsVi,
      String referenceThreshold,
      Boolean safetyCritical,
      Integer sortOrder,
      Boolean required,
      BigDecimal defaultUnitPriceVnd) {
    this(
        templateType,
        categoryId,
        category,
        label,
        labelVi,
        details,
        detailsVi,
        referenceThreshold,
        safetyCritical,
        sortOrder,
        required,
        defaultUnitPriceVnd,
        null);
  }
}
