package com.smartdroneinspection.assets.api.dto.request;

import com.smartdroneinspection.shared.api.GeoPoint;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateAssetRequest(
    @NotBlank @Size(max = 64) String code,
    @NotBlank @Size(max = 200) String name,
    @Size(max = 2000) String description,
    @NotNull UUID categoryId,
    @NotBlank @Size(max = 500) String locationText,
    BigDecimal latitude,
    BigDecimal longitude,
    @Size(max = 1000) String ownershipInformation,
    List<String> inspectionItems,
    @DecimalMin(value = "0.0", inclusive = true) @Digits(integer = 6, fraction = 2)
        BigDecimal structureHeightMeters,
    @DecimalMin(value = "0.0", inclusive = true) @Digits(integer = 10, fraction = 2)
        BigDecimal footprintAreaSquareMeters,
    List<GeoPoint> boundaryPolygon) {

  public CreateAssetRequest {
    inspectionItems = inspectionItems == null ? List.of() : List.copyOf(inspectionItems);
    boundaryPolygon = boundaryPolygon == null ? List.of() : List.copyOf(boundaryPolygon);
  }

  public CreateAssetRequest(
      String code,
      String name,
      String description,
      UUID categoryId,
      String locationText,
      BigDecimal latitude,
      BigDecimal longitude,
      String ownershipInformation,
      List<String> inspectionItems,
      BigDecimal structureHeightMeters,
      BigDecimal footprintAreaSquareMeters) {
    this(
        code,
        name,
        description,
        categoryId,
        locationText,
        latitude,
        longitude,
        ownershipInformation,
        inspectionItems,
        structureHeightMeters,
        footprintAreaSquareMeters,
        List.of());
  }

  public CreateAssetRequest(
      String code,
      String name,
      String description,
      UUID categoryId,
      String locationText,
      BigDecimal latitude,
      BigDecimal longitude,
      String ownershipInformation,
      List<String> inspectionItems) {
    this(
        code,
        name,
        description,
        categoryId,
        locationText,
        latitude,
        longitude,
        ownershipInformation,
        inspectionItems,
        null,
        null);
  }

  public CreateAssetRequest(
      String code,
      String name,
      String description,
      UUID categoryId,
      String locationText,
      BigDecimal latitude,
      BigDecimal longitude,
      String ownershipInformation) {
    this(
        code,
        name,
        description,
        categoryId,
        locationText,
        latitude,
        longitude,
        ownershipInformation,
        List.of(),
        null,
        null);
  }
}
