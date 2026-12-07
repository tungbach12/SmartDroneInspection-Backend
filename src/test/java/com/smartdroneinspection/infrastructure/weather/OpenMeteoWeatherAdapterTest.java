package com.smartdroneinspection.infrastructure.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class OpenMeteoWeatherAdapterTest {

  @Test
  void parsesOpenMeteoCurrentWeatherResponseAccurately() {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    OpenMeteoWeatherAdapter adapter =
        new OpenMeteoWeatherAdapter(
            true, "https://api.open-meteo.com/v1/forecast", builder.build(), new ObjectMapper());

    String json =
        """
        {
          "current": {
            "time": "2026-12-06T08:00",
            "temperature_2m": 31.4,
            "relative_humidity_2m": 68,
            "apparent_temperature": 34.0,
            "precipitation": 0.0,
            "weather_code": 2,
            "cloud_cover": 40,
            "wind_speed_10m": 4.8,
            "wind_direction_10m": 135,
            "wind_gusts_10m": 7.2,
            "visibility": 12500.0
          }
        }
        """;

    server
        .expect(
            requestTo(
                org.hamcrest.Matchers.startsWith(
                    "https://api.open-meteo.com/v1/forecast?latitude=10.7789")))
        .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

    var snap =
        adapter.fetchCurrentWeather(BigDecimal.valueOf(10.7789), BigDecimal.valueOf(106.7082));

    assertThat(snap.liveAvailable()).isTrue();
    assertThat(snap.temperatureC()).isEqualTo(31.4);
    assertThat(snap.windSpeedMs()).isEqualTo(4.8);
    assertThat(snap.windGustsMs()).isEqualTo(7.2);
    assertThat(snap.visibilityKm()).isEqualTo(12.5);
    assertThat(snap.conditionLabel()).isEqualTo("Partly cloudy");
    server.verify();
  }

  @Test
  void degradesGracefullyWhenOpenMeteoErrorsOrIsDisabled() {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    OpenMeteoWeatherAdapter adapter =
        new OpenMeteoWeatherAdapter(
            true, "https://api.open-meteo.com/v1/forecast", builder.build(), new ObjectMapper());

    server
        .expect(requestTo(org.hamcrest.Matchers.containsString("open-meteo")))
        .andRespond(withServerError());

    var failed =
        adapter.fetchCurrentWeather(BigDecimal.valueOf(10.7789), BigDecimal.valueOf(106.7082));
    assertThat(failed.liveAvailable()).isFalse();

    OpenMeteoWeatherAdapter disabled =
        new OpenMeteoWeatherAdapter(
            false, "https://api.open-meteo.com/v1/forecast", builder.build(), new ObjectMapper());
    var off =
        disabled.fetchCurrentWeather(BigDecimal.valueOf(10.7789), BigDecimal.valueOf(106.7082));
    assertThat(off.liveAvailable()).isFalse();
  }
}
