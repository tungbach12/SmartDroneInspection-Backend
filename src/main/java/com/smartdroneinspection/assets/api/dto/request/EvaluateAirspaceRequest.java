package com.smartdroneinspection.assets.api.dto.request;

import com.smartdroneinspection.shared.api.GeoPoint;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

public record EvaluateAirspaceRequest(
    @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
    @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude,
    List<GeoPoint> boundaryPolygon) {

  public EvaluateAirspaceRequest(BigDecimal latitude, BigDecimal longitude) {
    this(latitude, longitude, List.of());
  }
}
