package com.smartdroneinspection.assets.api;

import com.smartdroneinspection.assets.api.dto.request.EvaluateAirspaceRequest;
import com.smartdroneinspection.assets.api.dto.response.AirspaceEvaluationResponse;
import com.smartdroneinspection.assets.api.dto.response.AirspaceZoneResponse;
import com.smartdroneinspection.assets.service.AirspaceAdvisoryService;
import com.smartdroneinspection.shared.api.ApiResponse;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/airspace")
public class AirspaceController {

  private final AirspaceAdvisoryService airspaceService;

  public AirspaceController(AirspaceAdvisoryService airspaceService) {
    this.airspaceService = airspaceService;
  }

  @GetMapping("/zones")
  public ApiResponse<List<AirspaceZoneResponse>> listZones() {
    return ApiResponse.success(airspaceService.listZones());
  }

  @GetMapping(
      value = "/zones",
      params = {"minLat", "maxLat", "minLon", "maxLon"})
  public ApiResponse<List<AirspaceZoneResponse>> listZonesInBounds(
      @RequestParam BigDecimal minLat,
      @RequestParam BigDecimal maxLat,
      @RequestParam BigDecimal minLon,
      @RequestParam BigDecimal maxLon,
      @RequestParam(required = false) Integer limit) {
    return ApiResponse.success(
        airspaceService.listZonesInBounds(minLat, maxLat, minLon, maxLon, limit));
  }

  /**
   * @deprecated Use {@code POST /api/v1/airspace/evaluate} with JSON body.
   */
  @Deprecated(since = "v1.1", forRemoval = true)
  @GetMapping("/evaluate")
  public ApiResponse<AirspaceEvaluationResponse> evaluateGet(
      @RequestParam BigDecimal latitude, @RequestParam BigDecimal longitude) {
    return ApiResponse.success(airspaceService.evaluate(latitude, longitude));
  }

  @PostMapping("/evaluate")
  public ApiResponse<AirspaceEvaluationResponse> evaluate(
      @Valid @RequestBody EvaluateAirspaceRequest request) {
    if (request.boundaryPolygon() != null && request.boundaryPolygon().size() >= 3) {
      return ApiResponse.success(
          airspaceService.evaluatePolygon(
              request.latitude(), request.longitude(), request.boundaryPolygon()));
    }
    return ApiResponse.success(airspaceService.evaluate(request.latitude(), request.longitude()));
  }
}
