package com.smartdroneinspection.assets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartdroneinspection.assets.api.dto.response.AirspaceEvaluationResponse;
import com.smartdroneinspection.assets.api.dto.response.AirspaceZoneResponse;
import com.smartdroneinspection.assets.service.AirspaceAdvisoryService;
import com.smartdroneinspection.assets.service.CustomerAirspacePolicyAdapter;
import com.smartdroneinspection.shared.api.AirspaceZoneInfo;
import com.smartdroneinspection.shared.api.CustomerAirspaceStatus;
import com.smartdroneinspection.shared.api.GeoPoint;
import com.smartdroneinspection.shared.api.PolygonGeometry;
import com.smartdroneinspection.shared.exception.BusinessException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class AirspaceAdvisoryServiceTest {

  private final AirspaceAdvisoryService service = new AirspaceAdvisoryService();

  @Test
  void listsPublishedVietnamNoFlyAndRestrictedAirspaceZones() {
    List<AirspaceZoneResponse> zones = service.listZones();

    assertThat(zones).isNotEmpty();
    assertThat(zones)
        .extracting(AirspaceZoneResponse::zoneType)
        .contains("NO_FLY_ZONE", "RESTRICTED_ZONE");
    assertThat(zones)
        .allSatisfy(
            zone -> {
              assertThat(zone.code()).isNotBlank();
              assertThat(zone.name()).isNotBlank();
              assertThat(zone.radiusMeters()).isPositive();
              assertThat(zone.legalBasis()).isNotBlank();
            });
  }

  @Test
  void classifiesCoordinatesInsideProhibitedCoreAsNoFlyZoneWithMsg28Warning() {
    AirspaceEvaluationResponse result =
        service.evaluate(BigDecimal.valueOf(10.8188), BigDecimal.valueOf(106.6519));

    assertThat(result.classification()).isEqualTo("NO_FLY_ZONE");
    assertThat(result.messageCode()).isEqualTo("MSG28");
    assertThat(result.advisoryMessage())
        .isEqualTo(
            "A possible restriction is indicated. Verify current applicable authority permission; this lookup is not a flight permit.");
    assertThat(result.portalUrl()).isEqualTo("https://cambay.mod.gov.vn");
    assertThat(result.matchingZones())
        .anySatisfy(zone -> assertThat(zone.zoneType()).isEqualTo("NO_FLY_ZONE"));
  }

  @Test
  void classifiesThuThiemBridgeCoordinatesAsRestrictedAirspaceWithMsg28Warning() {
    AirspaceEvaluationResponse result =
        service.evaluate(BigDecimal.valueOf(10.7889), BigDecimal.valueOf(106.7222));

    assertThat(result.classification()).isEqualTo("RESTRICTED_ZONE");
    assertThat(result.messageCode()).isEqualTo("MSG28");
    assertThat(result.advisoryMessage())
        .isEqualTo(
            "A possible restriction is indicated. Verify current applicable authority permission; this lookup is not a flight permit.");
    assertThat(result.matchingZones()).isNotEmpty();
    assertThat(result.matchingZones()).allMatch(zone -> "RESTRICTED_ZONE".equals(zone.zoneType()));
  }

  @Test
  void classifiesUnrestrictedCoordinatesAsClearZone() {
    AirspaceEvaluationResponse result =
        service.evaluate(BigDecimal.valueOf(10.5500), BigDecimal.valueOf(106.8500));

    assertThat(result.classification()).isEqualTo("CLEAR_ZONE");
    assertThat(result.messageCode()).isEqualTo("AIRSPACE_CLEAR");
    assertThat(result.matchingZones()).isEmpty();
  }

  @Test
  void rejectsOutOfRangeCoordinates() {
    assertThatThrownBy(
            () -> service.evaluate(BigDecimal.valueOf(95.0), BigDecimal.valueOf(106.7082)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Latitude must be between -90 and 90");
  }

  @Test
  void adapterExposesZoneCeilingAndAuthorityForRestrictedZone() {
    CustomerAirspacePolicyAdapter adapter = new CustomerAirspacePolicyAdapter(service);

    AirspaceZoneInfo info =
        adapter.evaluateZone(BigDecimal.valueOf(10.7889), BigDecimal.valueOf(106.7222));

    assertThat(info.status()).isEqualTo(CustomerAirspaceStatus.RESTRICTED_ZONE);
    assertThat(info.zoneCode()).isEqualTo("VN-RES-SGN-SAIGON-RIVER");
    assertThat(info.maxAltitudeMeters()).isEqualTo(120);
    assertThat(info.authority()).isNotBlank();
  }

  @Test
  void detectsFootprintPerimeterOverlapIntoAdjacentNoFlyZone() {
    // (10.52035, 106.73095) is ~61 m outside BQP-CB-45715 (layer_id=1 NO_FLY_ZONE).
    BigDecimal boundaryLat = BigDecimal.valueOf(10.52035);
    BigDecimal boundaryLon = BigDecimal.valueOf(106.73095);

    assertThat(service.evaluate(boundaryLat, boundaryLon).classification())
        .isNotEqualTo("NO_FLY_ZONE");
    // 1,000 m^2 -> ~17.8 m radius (stays outside BQP-CB-45715)
    assertThat(
            service.findFootprintNoFlyOverlap(boundaryLat, boundaryLon, BigDecimal.valueOf(1000)))
        .isEmpty();
    // 100,000 m^2 -> ~178.4 m radius (crosses ~61 m gap into BQP-CB-45715 NO_FLY_ZONE)
    assertThat(
            service.findFootprintNoFlyOverlap(
                boundaryLat, boundaryLon, BigDecimal.valueOf(100_000)))
        .isPresent()
        .get()
        .satisfies(zone -> assertThat(zone.code()).isEqualTo("BQP-CB-45715"));
  }

  @Test
  void evaluatesPolygonIntersectionAndTelemetry50mProximity() {
    List<GeoPoint> overlappingPoly =
        List.of(
            new GeoPoint(10.8515, 106.6510),
            new GeoPoint(10.8515, 106.6528),
            new GeoPoint(10.8495, 106.6528),
            new GeoPoint(10.8495, 106.6510));
    AirspaceEvaluationResponse polyEval = service.evaluatePolygon(null, null, overlappingPoly);
    assertThat(polyEval.classification()).isEqualTo("NO_FLY_ZONE");
    assertThat(polyEval.boundaryPolygon()).hasSize(4);

    PolygonGeometry.CentroidAndArea metrics =
        PolygonGeometry.computeCentroidAndArea(overlappingPoly);
    assertThat(metrics.areaSquareMeters().doubleValue()).isGreaterThan(35_000.0);

    CustomerAirspacePolicyAdapter adapter = new CustomerAirspacePolicyAdapter(service);
    // North vertex of curated TSN 3500m polygon is ~10.850276; +0.00027 deg (~30m north) is inside
    // the 50m buffer of curated zones
    var curatedNear =
        AirspaceAdvisoryService.evaluateTelemetryAgainstZones(
            10.850546, 106.6519, 50.0, service.listZones(), List.of());
    assertThat(curatedNear.insideNoFlyZone()).isFalse();
    assertThat(curatedNear.withinBuffer()).isTrue();
    assertThat(curatedNear.distanceToNearestNoFlyMeters()).isBetween(10.0, 50.0);

    // Real BQP zone edge (~61 m outside BQP-CB-45715): outside 50 m default buffer, inside 100 m
    // configurable buffer
    var bqpOutside50 =
        adapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.52035), BigDecimal.valueOf(106.73095), 50.0);
    assertThat(bqpOutside50.insideNoFlyZone()).isFalse();
    assertThat(bqpOutside50.withinBuffer()).isFalse();
    assertThat(bqpOutside50.distanceToNearestNoFlyMeters()).isBetween(45.0, 80.0);

    var bqpInside100 =
        adapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.52035), BigDecimal.valueOf(106.73095), 100.0);
    assertThat(bqpInside100.insideNoFlyZone()).isFalse();
    assertThat(bqpInside100.withinBuffer()).isTrue();
    assertThat(bqpInside100.zoneCode()).isEqualTo("BQP-CB-45715");

    var inside =
        adapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.8188), BigDecimal.valueOf(106.6519), 50.0);
    assertThat(inside.insideNoFlyZone()).isTrue();
    assertThat(inside.distanceToNearestNoFlyMeters()).isEqualTo(0.0);

    // Polygon far in clear countryside & fallback when fewer than 3 points
    var fallback =
        service.evaluatePolygon(BigDecimal.valueOf(10.50), BigDecimal.valueOf(106.90), List.of());
    assertThat(fallback.classification()).isEqualTo("CLEAR_ZONE");
    var clearPoly =
        service.evaluatePolygon(
            null,
            null,
            List.of(
                new GeoPoint(10.500, 106.900),
                new GeoPoint(10.501, 106.900),
                new GeoPoint(10.501, 106.901)));
    assertThat(clearPoly.classification()).isEqualTo("CLEAR_ZONE");
    assertThat(clearPoly.isClearForCustomerOnboarding()).isTrue();
  }

  @Test
  void evaluatesOfficialBqpCambayPolygonsAcrossVietnamAndQueriesByBounds() {
    AirspaceEvaluationResponse hanoiCenter =
        service.evaluate(BigDecimal.valueOf(21.0285), BigDecimal.valueOf(105.8542));
    assertThat(hanoiCenter.classification()).isEqualTo("NO_FLY_ZONE");
    assertThat(hanoiCenter.matchingZones())
        .anySatisfy(
            z -> {
              assertThat(z.code()).startsWith("BQP-CB-");
              assertThat(z.zoneType()).isEqualTo("NO_FLY_ZONE");
              assertThat(z.polygonCoordinates()).hasSizeGreaterThanOrEqualTo(3);
            });

    AirspaceEvaluationResponse phuQuoc =
        service.evaluate(BigDecimal.valueOf(10.2270), BigDecimal.valueOf(103.9910));
    assertThat(phuQuoc.classification()).isEqualTo("NO_FLY_ZONE");
    assertThat(phuQuoc.matchingZones()).anyMatch(z -> "BQP-CB-47022".equals(z.code()));

    AirspaceEvaluationResponse hcbZone =
        service.evaluate(BigDecimal.valueOf(10.89016), BigDecimal.valueOf(106.81464));
    assertThat(hcbZone.classification()).isEqualTo("RESTRICTED_ZONE");
    assertThat(hcbZone.matchingZones()).anyMatch(z -> "BQP-HCB-51582".equals(z.code()));

    AirspaceEvaluationResponse bqpPolyEval =
        service.evaluatePolygon(
            null,
            null,
            List.of(
                new GeoPoint(10.4105, 106.9545),
                new GeoPoint(10.4115, 106.9545),
                new GeoPoint(10.4115, 106.9555)));
    assertThat(bqpPolyEval.classification()).isEqualTo("NO_FLY_ZONE");
    assertThat(bqpPolyEval.matchingZones()).anyMatch(z -> "BQP-CB-45516".equals(z.code()));

    List<AirspaceZoneResponse> bounded =
        service.listZonesInBounds(
            BigDecimal.valueOf(10.75),
            BigDecimal.valueOf(10.82),
            BigDecimal.valueOf(106.66),
            BigDecimal.valueOf(106.73),
            50);
    assertThat(bounded).hasSizeGreaterThan(10).hasSizeLessThanOrEqualTo(50);
    assertThat(bounded).anyMatch(z -> z.code().startsWith("BQP-"));

    assertThatThrownBy(
            () ->
                service.listZonesInBounds(
                    BigDecimal.valueOf(10.9),
                    BigDecimal.valueOf(10.7),
                    BigDecimal.valueOf(106.6),
                    BigDecimal.valueOf(106.8),
                    10))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("minLat/minLon must not exceed maxLat/maxLon");
  }
}
