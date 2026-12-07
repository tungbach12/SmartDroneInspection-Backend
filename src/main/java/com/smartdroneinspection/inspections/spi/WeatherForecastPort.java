package com.smartdroneinspection.inspections.spi;

import java.math.BigDecimal;
import java.time.Instant;

/** SPI port providing current meteorological observations for dispatch & pre-flight checks. */
public interface WeatherForecastPort {

  CurrentWeatherSnapshot fetchCurrentWeather(BigDecimal latitude, BigDecimal longitude);

  record CurrentWeatherSnapshot(
      Instant observedAt,
      Double temperatureC,
      Double apparentTemperatureC,
      Integer humidityPercent,
      Double windSpeedMs,
      Double windGustsMs,
      Integer windDirectionDeg,
      Double precipitationMm,
      Integer cloudCoverPercent,
      Double visibilityKm,
      Integer wmoWeatherCode,
      String conditionLabel,
      String providerName,
      boolean liveAvailable) {}
}
