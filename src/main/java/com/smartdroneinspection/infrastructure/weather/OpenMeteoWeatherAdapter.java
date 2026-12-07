package com.smartdroneinspection.infrastructure.weather;

import com.smartdroneinspection.inspections.spi.WeatherForecastPort;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Fetches live current weather conditions from Open-Meteo (free, no API key) and degrades
 * gracefully if outbound HTTP is disabled or unavailable.
 */
@Component
public class OpenMeteoWeatherAdapter implements WeatherForecastPort {

  private static final Logger log = LoggerFactory.getLogger(OpenMeteoWeatherAdapter.class);
  private static final String PROVIDER_NAME = "Open-Meteo";

  private final boolean enabled;
  private final String baseUrl;
  private final RestClient restClient;
  private final ObjectMapper objectMapper;

  @Autowired
  public OpenMeteoWeatherAdapter(
      @Value("${app.weather.open-meteo.enabled:true}") boolean enabled,
      @Value("${app.weather.open-meteo.base-url:https://api.open-meteo.com/v1/forecast}")
          String baseUrl,
      ObjectMapper objectMapper) {
    this(enabled, baseUrl, buildDefaultRestClient(), objectMapper);
  }

  OpenMeteoWeatherAdapter(
      boolean enabled, String baseUrl, RestClient restClient, ObjectMapper objectMapper) {
    this.enabled = enabled;
    this.baseUrl = baseUrl;
    this.restClient = restClient;
    this.objectMapper = objectMapper;
  }

  @Override
  public CurrentWeatherSnapshot fetchCurrentWeather(BigDecimal latitude, BigDecimal longitude) {
    if (!enabled || latitude == null || longitude == null) {
      return unavailableSnapshot("Disabled or missing coordinates");
    }
    try {
      String uri =
          UriComponentsBuilder.fromUriString(baseUrl)
              .queryParam("latitude", latitude)
              .queryParam("longitude", longitude)
              .queryParam(
                  "current",
                  "temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,cloud_cover,wind_speed_10m,wind_direction_10m,wind_gusts_10m,visibility")
              .queryParam("wind_speed_unit", "ms")
              .queryParam("timezone", "UTC")
              .toUriString();

      String body = restClient.get().uri(uri).retrieve().body(String.class);
      if (body == null || body.isBlank()) {
        return unavailableSnapshot("Empty response");
      }
      JsonNode root = objectMapper.readTree(body);
      JsonNode current = root.get("current");
      if (current == null || current.isNull()) {
        return unavailableSnapshot("Missing current weather block");
      }

      Instant observedAt = parseObservedAt(current.get("time"));
      Double temperatureC = nullableDouble(current, "temperature_2m");
      Double apparentTempC = nullableDouble(current, "apparent_temperature");
      Integer humidity = nullableInt(current, "relative_humidity_2m");
      Double windSpeedMs = nullableDouble(current, "wind_speed_10m");
      Double windGustsMs = nullableDouble(current, "wind_gusts_10m");
      Integer windDir = nullableInt(current, "wind_direction_10m");
      Double precipMm = nullableDouble(current, "precipitation");
      Integer cloudPct = nullableInt(current, "cloud_cover");
      Double visMeters = nullableDouble(current, "visibility");
      Double visibilityKm =
          visMeters != null ? Math.round((visMeters / 1000.0) * 10.0) / 10.0 : null;
      Integer wmoCode = nullableInt(current, "weather_code");

      return new CurrentWeatherSnapshot(
          observedAt,
          temperatureC,
          apparentTempC,
          humidity,
          windSpeedMs,
          windGustsMs,
          windDir,
          precipMm,
          cloudPct,
          visibilityKm,
          wmoCode,
          describeWmoCode(wmoCode),
          PROVIDER_NAME,
          true);
    } catch (Exception ex) {
      log.warn(
          "Open-Meteo current weather lookup failed ({}, {}): {}",
          latitude,
          longitude,
          ex.getMessage());
      return unavailableSnapshot("Unavailable");
    }
  }

  private static RestClient buildDefaultRestClient() {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(3));
    factory.setReadTimeout(Duration.ofSeconds(5));
    return RestClient.builder().requestFactory(factory).build();
  }

  private static CurrentWeatherSnapshot unavailableSnapshot(String label) {
    return new CurrentWeatherSnapshot(
        Instant.now(),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        label,
        PROVIDER_NAME,
        false);
  }

  private static Instant parseObservedAt(JsonNode node) {
    if (node == null || node.isNull()) {
      return Instant.now();
    }
    String raw = node.asString("");
    if (raw.isBlank()) {
      return Instant.now();
    }
    try {
      return Instant.parse(raw);
    } catch (Exception ignored) {
      try {
        return LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC);
      } catch (Exception ignoredAgain) {
        return Instant.now();
      }
    }
  }

  private static Double nullableDouble(JsonNode parent, String field) {
    JsonNode node = parent.get(field);
    return node == null || node.isNull() || !node.isNumber() ? null : node.asDouble();
  }

  private static Integer nullableInt(JsonNode parent, String field) {
    JsonNode node = parent.get(field);
    return node == null || node.isNull() || !node.isNumber() ? null : node.asInt();
  }

  static String describeWmoCode(Integer code) {
    if (code == null) return "Unknown";
    if (code == 0) return "Clear sky";
    if (code <= 3) return "Partly cloudy";
    if (code == 45 || code == 48) return "Fog / Mist";
    if (code >= 51 && code <= 57) return "Drizzle";
    if (code >= 61 && code <= 67) return "Rain";
    if (code >= 71 && code <= 77) return "Snow / Ice";
    if (code >= 80 && code <= 82) return "Rain showers";
    if (code >= 85 && code <= 86) return "Heavy showers";
    if (code >= 95) return "Thunderstorm";
    return "Overcast";
  }
}
