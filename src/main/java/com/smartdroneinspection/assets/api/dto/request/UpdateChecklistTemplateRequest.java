package com.smartdroneinspection.assets.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record UpdateChecklistTemplateRequest(
    @Size(max = 64) String category,
    @NotBlank @Size(max = 300) String label,
    @Size(max = 300) String labelVi,
    @Size(max = 1000) String details,
    @Size(max = 1000) String detailsVi,
    @Size(max = 120) String referenceThreshold,
    Boolean safetyCritical,
    Integer sortOrder,
    Boolean active,
    Boolean required,
    @DecimalMin("0") BigDecimal defaultUnitPriceVnd,
    Boolean clearDefaultUnitPrice,
    @Size(max = 32) String defaultUnitBasis,
    @jakarta.validation.constraints.Min(0) Integer defaultMinPhotos,
    @jakarta.validation.constraints.Min(0) Integer defaultMinVideos) {

  public UpdateChecklistTemplateRequest(
      String category,
      String label,
      String labelVi,
      String details,
      String detailsVi,
      String referenceThreshold,
      Boolean safetyCritical,
      Integer sortOrder,
      Boolean active,
      Boolean required,
      BigDecimal defaultUnitPriceVnd,
      Boolean clearDefaultUnitPrice,
      String defaultUnitBasis) {
    this(
        category,
        label,
        labelVi,
        details,
        detailsVi,
        referenceThreshold,
        safetyCritical,
        sortOrder,
        active,
        required,
        defaultUnitPriceVnd,
        clearDefaultUnitPrice,
        defaultUnitBasis,
        null,
        null);
  }

  public UpdateChecklistTemplateRequest(
      String label, Integer sortOrder, Boolean active, Boolean required) {
    this(null, label, null, null, null, null, null, sortOrder, active, required, null, null, null);
  }

  public UpdateChecklistTemplateRequest(
      String category,
      String label,
      String labelVi,
      String details,
      String detailsVi,
      String referenceThreshold,
      Boolean safetyCritical,
      Integer sortOrder,
      Boolean active,
      Boolean required,
      BigDecimal defaultUnitPriceVnd,
      Boolean clearDefaultUnitPrice) {
    this(
        category,
        label,
        labelVi,
        details,
        detailsVi,
        referenceThreshold,
        safetyCritical,
        sortOrder,
        active,
        required,
        defaultUnitPriceVnd,
        clearDefaultUnitPrice,
        null);
  }
}
