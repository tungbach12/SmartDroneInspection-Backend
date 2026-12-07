package com.smartdroneinspection.inspections.api;

import com.smartdroneinspection.inspections.api.dto.response.WeatherSuitabilityResponse;
import com.smartdroneinspection.inspections.service.WeatherSuitabilityService;
import com.smartdroneinspection.shared.api.ApiResponse;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/inspections/{inspectionId}/weather-check")
public class InspectionWeatherController {

  private final WeatherSuitabilityService weatherService;

  public InspectionWeatherController(WeatherSuitabilityService weatherService) {
    this.weatherService = weatherService;
  }

  @GetMapping
  @PreAuthorize("hasAnyRole('INSPECTOR', 'MANAGER', 'ADMIN', 'CUSTOMER')")
  public ApiResponse<WeatherSuitabilityResponse> checkCurrentWeather(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID inspectionId) {
    return ApiResponse.success(
        weatherService.evaluateCurrentWeather(UUID.fromString(jwt.getSubject()), inspectionId));
  }
}
