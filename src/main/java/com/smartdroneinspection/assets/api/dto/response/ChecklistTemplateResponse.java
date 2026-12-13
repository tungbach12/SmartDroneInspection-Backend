package com.smartdroneinspection.assets.api.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

public record ChecklistTemplateResponse(
    UUID id,
    String templateType,
    UUID categoryId,
    String category,
    String label,
    String labelVi,
    String details,
    String detailsVi,
    String referenceThreshold,
    boolean safetyCritical,
    int sortOrder,
    boolean active,
    boolean required,
    BigDecimal defaultUnitPriceVnd,
    int defaultMinPhotos,
    int defaultMinVideos) {

  public ChecklistTemplateResponse(
      UUID id,
      String templateType,
      UUID categoryId,
      String category,
      String label,
      String labelVi,
      String details,
      String detailsVi,
      String referenceThreshold,
      boolean safetyCritical,
      int sortOrder,
      boolean active,
      boolean required) {
    this(
        id,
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
        active,
        required,
        null);
  }

  public ChecklistTemplateResponse(
      UUID id,
      String templateType,
      UUID categoryId,
      String category,
      String label,
      String labelVi,
      String details,
      String detailsVi,
      String referenceThreshold,
      boolean safetyCritical,
      int sortOrder,
      boolean active,
      boolean required,
      BigDecimal defaultUnitPriceVnd) {
    this(
        id,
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
        active,
        required,
        defaultUnitPriceVnd,
        0,
        0);
  }

  public ChecklistTemplateResponse(
      UUID id,
      String templateType,
      UUID categoryId,
      String label,
      int sortOrder,
      boolean active,
      boolean required,
      BigDecimal defaultUnitPriceVnd) {
    this(
        id,
        templateType,
        categoryId,
        "GENERAL",
        label,
        null,
        null,
        null,
        null,
        false,
        sortOrder,
        active,
        required,
        defaultUnitPriceVnd);
  }

  public ChecklistTemplateResponse(
      UUID id,
      String templateType,
      UUID categoryId,
      String label,
      int sortOrder,
      boolean active,
      boolean required) {
    this(
        id,
        templateType,
        categoryId,
        "GENERAL",
        label,
        null,
        null,
        null,
        null,
        false,
        sortOrder,
        active,
        required,
        null);
  }
}
