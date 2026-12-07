package com.smartdroneinspection.inspections.api.dto.response;

import com.smartdroneinspection.inspections.spi.WeatherForecastPort;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record WeatherSuitabilityResponse(
    UUID inspectionId,
    UUID assetId,
    String assetName,
    BigDecimal latitude,
    BigDecimal longitude,
    UUID droneId,
    String droneModel,
    Double droneMaxWindResistanceMps,
    boolean droneWindLimitAssumed,
    String verdict,
    List<String> reasons,
    WeatherForecastPort.CurrentWeatherSnapshot current) {

  public WeatherSuitabilityResponse {
    reasons = reasons == null ? List.of() : List.copyOf(reasons);
  }
}
