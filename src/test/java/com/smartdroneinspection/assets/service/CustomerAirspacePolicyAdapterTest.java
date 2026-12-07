package com.smartdroneinspection.assets.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.api.dto.response.AirspaceEvaluationResponse;
import com.smartdroneinspection.assets.api.dto.response.AirspaceZoneResponse;
import com.smartdroneinspection.assets.domain.AirspaceZone;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import com.smartdroneinspection.shared.api.CustomerAirspaceStatus;
import com.smartdroneinspection.shared.api.GeoPoint;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerAirspacePolicyAdapterTest {

  private static final List<GeoPoint> BOX =
      List.of(
          new GeoPoint(10.800, 106.650),
          new GeoPoint(10.800, 106.660),
          new GeoPoint(10.810, 106.660),
          new GeoPoint(10.810, 106.650));

  @Test
  void evaluatesOnboardingZoneTelemetryAndListActiveZonesAcrossAllBranches() {
    AirspaceAdvisoryService advisory = mock(AirspaceAdvisoryService.class);
    CustomerAirspacePolicyAdapter adapter = new CustomerAirspacePolicyAdapter(advisory);

    AirspaceZoneResponse nfz =
        new AirspaceZoneResponse(
            "NFZ-1",
            "Core NFZ",
            "HCM",
            "NO_FLY_ZONE",
            BigDecimal.valueOf(10.805),
            BigDecimal.valueOf(106.655),
            500,
            0,
            "CAAV",
            "ND-125",
            "No fly",
            0L,
            "POLYGON",
            BOX);
    AirspaceZoneResponse res =
        new AirspaceZoneResponse(
            "RES-1",
            "Restricted",
            "HCM",
            "RESTRICTED_ZONE",
            BigDecimal.valueOf(10.770),
            BigDecimal.valueOf(106.700),
            1000,
            50,
            "CAAV",
            "ND-125",
            "Restricted",
            0L,
            "POLYGON",
            List.of(
                new GeoPoint(10.768, 106.698),
                new GeoPoint(10.768, 106.702),
                new GeoPoint(10.772, 106.702),
                new GeoPoint(10.772, 106.698)));

    when(advisory.listZones()).thenReturn(List.of(nfz, res));
    assertThat(adapter.listActiveZones()).hasSize(2);

    // Inside NFZ polygon
    var insideNfz =
        adapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.805), BigDecimal.valueOf(106.655), 50.0);
    assertThat(insideNfz.insideNoFlyZone()).isTrue();
    // Just ~25m outside northern boundary 10.810
    var nearNfz =
        adapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.81022), BigDecimal.valueOf(106.655), 50.0);
    assertThat(nearNfz.insideNoFlyZone()).isFalse();
    assertThat(nearNfz.withinBuffer()).isTrue();
    // Inside restricted zone only
    var inRes =
        adapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.770), BigDecimal.valueOf(106.700), 50.0);
    assertThat(inRes.insideRestrictedZone()).isTrue();
    // Clear far point + null coordinates
    var clear =
        adapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.500), BigDecimal.valueOf(106.900), 50.0);
    assertThat(clear.zoneType()).isEqualTo("CLEAR_ZONE");
    assertThat(adapter.evaluateTelemetryPoint(null, null, 50.0).zoneType()).isNull();

    // evaluateCustomerOnboarding & evaluateZone mappings + exception fallback
    when(advisory.evaluate(BigDecimal.ONE, BigDecimal.ONE))
        .thenReturn(
            new AirspaceEvaluationResponse(
                BigDecimal.ONE,
                BigDecimal.ONE,
                "CLEAR_ZONE",
                "OK",
                "Clear",
                "",
                List.of(),
                List.of()));
    assertThat(adapter.evaluateCustomerOnboarding(BigDecimal.ONE, BigDecimal.ONE).status())
        .isEqualTo(CustomerAirspaceStatus.CLEAR_ZONE);
    assertThat(adapter.evaluateZone(BigDecimal.ONE, BigDecimal.ONE).status())
        .isEqualTo(CustomerAirspaceStatus.CLEAR_ZONE);

    when(advisory.evaluate(BigDecimal.TEN, BigDecimal.TEN)).thenThrow(new RuntimeException("boom"));
    assertThat(adapter.evaluateCustomerOnboarding(BigDecimal.TEN, BigDecimal.TEN).status())
        .isEqualTo(CustomerAirspaceStatus.ERROR);
    assertThat(adapter.evaluateZone(BigDecimal.TEN, BigDecimal.TEN).status())
        .isEqualTo(CustomerAirspaceStatus.ERROR);
    assertThat(adapter.evaluateZone(null, null).status()).isEqualTo(CustomerAirspaceStatus.UNKNOWN);

    // Default AirspaceZoneAdvisor fallback + AirspaceZone domain entity coverage
    AirspaceZoneAdvisor fallbackAdvisor =
        (lat, lon) -> adapter.evaluateZone(BigDecimal.ONE, BigDecimal.ONE);
    assertThat(fallbackAdvisor.listActiveZones()).isEmpty();
    assertThat(
            fallbackAdvisor
                .evaluateTelemetryPoint(BigDecimal.ONE, BigDecimal.ONE, 50.0)
                .insideNoFlyZone())
        .isFalse();

    AirspaceZone entity =
        new AirspaceZone(
            UUID.randomUUID(),
            "Z1",
            "Name",
            "Region",
            "NO_FLY_ZONE",
            "POLYGON",
            BOX,
            BigDecimal.valueOf(10.8),
            BigDecimal.valueOf(106.65),
            500,
            0,
            "CAAV",
            "Law",
            "Desc",
            true);
    assertThat(entity.getCode()).isEqualTo("Z1");
    assertThat(entity.getPolygonCoordinates()).hasSize(4);
    assertThat(entity.isActive()).isTrue();

    // Real BQP cambay.mod.gov.vn proximity via AirspaceAdvisoryService
    AirspaceAdvisoryService realAdvisory = new AirspaceAdvisoryService(null);
    CustomerAirspacePolicyAdapter realAdapter = new CustomerAirspacePolicyAdapter(realAdvisory);
    // Center of Tan Son Nhat NO_FLY_ZONE must trigger insideNoFlyZone against BQP + curated zones
    var realBreach =
        realAdapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(10.8188), BigDecimal.valueOf(106.6519), 50.0);
    assertThat(realBreach.insideNoFlyZone()).isTrue();
    // Distant clear zone (e.g., Dau Tieng Solar) must remain clear
    var dauTiengClear =
        realAdapter.evaluateTelemetryPoint(
            BigDecimal.valueOf(11.3519), BigDecimal.valueOf(106.2842), 50.0);
    assertThat(dauTiengClear.insideNoFlyZone()).isFalse();
    assertThat(dauTiengClear.withinBuffer()).isFalse();
  }
}
