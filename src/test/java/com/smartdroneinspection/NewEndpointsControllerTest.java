package com.smartdroneinspection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.api.AirspaceController;
import com.smartdroneinspection.assets.api.dto.request.EvaluateAirspaceRequest;
import com.smartdroneinspection.assets.api.dto.response.AirspaceEvaluationResponse;
import com.smartdroneinspection.assets.service.AirspaceAdvisoryService;
import com.smartdroneinspection.contracts.api.GatewayTransactionAuditController;
import com.smartdroneinspection.contracts.api.dto.response.GatewayTransactionPageResponse;
import com.smartdroneinspection.contracts.service.GatewayTransactionAuditService;
import com.smartdroneinspection.inspections.api.AdminFlightLogController;
import com.smartdroneinspection.inspections.api.FindingWatermarkController;
import com.smartdroneinspection.inspections.api.InspectionWeatherController;
import com.smartdroneinspection.inspections.api.dto.response.AdminFlightLogPageResponse;
import com.smartdroneinspection.inspections.api.dto.response.WeatherSuitabilityResponse;
import com.smartdroneinspection.inspections.service.AdminFlightLogService;
import com.smartdroneinspection.inspections.service.DetectedImageWatermarkService;
import com.smartdroneinspection.inspections.service.DetectedImageWatermarkService.StampedImage;
import com.smartdroneinspection.inspections.service.WeatherSuitabilityService;
import com.smartdroneinspection.shared.api.GeoPoint;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class NewEndpointsControllerTest {

  @Test
  void delegatesCleanlyAcrossAllNewControllers() {
    UUID userId = UUID.randomUUID();
    Jwt jwt = Jwt.withTokenValue("tok").header("alg", "none").subject(userId.toString()).build();

    // AdminFlightLogController
    AdminFlightLogService flightLogService = mock(AdminFlightLogService.class);
    when(flightLogService.list(0, 25, null, null, null, null, null, null, null))
        .thenReturn(new AdminFlightLogPageResponse(List.of(), 0, 25, 0L, 0));
    assertThat(
            new AdminFlightLogController(flightLogService)
                .list(0, 25, null, null, null, null, null, null, null)
                .data()
                .items())
        .isEmpty();

    // GatewayTransactionAuditController
    GatewayTransactionAuditService txService = mock(GatewayTransactionAuditService.class);
    when(txService.list(0, 25, null, null, null, null, null, null))
        .thenReturn(
            new GatewayTransactionPageResponse(List.of(), 0, 25, 0L, 0, 0L, 0L, 0L, 0L, 0L));
    assertThat(
            new GatewayTransactionAuditController(txService)
                .list(0, 25, null, null, null, null, null, null)
                .data()
                .items())
        .isEmpty();

    // InspectionWeatherController
    WeatherSuitabilityService weatherService = mock(WeatherSuitabilityService.class);
    UUID inspId = UUID.randomUUID();
    when(weatherService.evaluateCurrentWeather(userId, inspId))
        .thenReturn(
            new WeatherSuitabilityResponse(
                inspId, null, null, null, null, null, null, 10.0, true, "SAFE", List.of(), null));
    assertThat(
            new InspectionWeatherController(weatherService)
                .checkCurrentWeather(jwt, inspId)
                .data()
                .verdict())
        .isEqualTo("SAFE");

    // FindingWatermarkController
    DetectedImageWatermarkService watermarkService = mock(DetectedImageWatermarkService.class);
    UUID findingId = UUID.randomUUID();
    when(watermarkService.renderStampedFindingImage(userId, inspId, findingId))
        .thenReturn(new StampedImage(new byte[] {1, 2}, "stamped.png", "image/png"));
    var imgResp =
        new FindingWatermarkController(watermarkService)
            .downloadStampedImage(jwt, inspId, findingId, true);
    assertThat(imgResp.getBody()).hasSize(2);
    assertThat(imgResp.getHeaders().getFirst("Content-Disposition")).contains("attachment");

    // AirspaceController (point + polygon + zones)
    AirspaceAdvisoryService airspaceService = mock(AirspaceAdvisoryService.class);
    BigDecimal lat = BigDecimal.valueOf(10.77);
    BigDecimal lon = BigDecimal.valueOf(106.70);
    List<GeoPoint> poly =
        List.of(
            new GeoPoint(10.77, 106.70), new GeoPoint(10.77, 106.71), new GeoPoint(10.78, 106.71));
    AirspaceEvaluationResponse eval =
        new AirspaceEvaluationResponse(
            lat, lon, "CLEAR_ZONE", "OK", "Clear", "", List.of(), List.of(), poly);
    when(airspaceService.listZones()).thenReturn(List.of());
    when(airspaceService.evaluate(lat, lon)).thenReturn(eval);
    when(airspaceService.evaluatePolygon(lat, lon, poly)).thenReturn(eval);

    AirspaceController airspaceController = new AirspaceController(airspaceService);
    assertThat(airspaceController.listZones().data()).isEmpty();
    assertThat(airspaceController.evaluateGet(lat, lon).data().isClearForCustomerOnboarding())
        .isTrue();
    assertThat(
            airspaceController
                .evaluate(new EvaluateAirspaceRequest(lat, lon, poly))
                .data()
                .classification())
        .isEqualTo("CLEAR_ZONE");
    assertThat(
            airspaceController
                .evaluate(new EvaluateAirspaceRequest(lat, lon, List.of()))
                .data()
                .classification())
        .isEqualTo("CLEAR_ZONE");
  }
}
