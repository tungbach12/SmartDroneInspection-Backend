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
    String defaultUnitBasis,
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
      boolean required,
      BigDecimal defaultUnitPriceVnd,
      String defaultUnitBasis) {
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
        defaultUnitBasis,
        0,
        0);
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
        null,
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
        null);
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
        label,
        sortOrder,
        active,
        required,
        defaultUnitPriceVnd,
        "FIXED");
  }

  public ChecklistTemplateResponse(
      UUID id,
      String templateType,
      UUID categoryId,
      String label,
      int sortOrder,
      boolean active,
      boolean required,
      BigDecimal defaultUnitPriceVnd,
      String defaultUnitBasis) {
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
        defaultUnitPriceVnd,
        defaultUnitBasis);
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
        null,
        null);
  }
}
