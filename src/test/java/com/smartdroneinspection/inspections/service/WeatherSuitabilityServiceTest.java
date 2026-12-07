package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.spi.WeatherForecastPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WeatherSuitabilityServiceTest {

  private InspectionRepository inspections;
  private AssetRepository assets;
  private DroneRepository drones;
  private UserAccess userAccess;
  private WeatherForecastPort weatherPort;
  private WeatherSuitabilityService service;

  private final UUID actorId = UUID.randomUUID();
  private final UUID inspectionId = UUID.randomUUID();
  private final UUID assetId = UUID.randomUUID();
  private final UUID droneId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    inspections = mock(InspectionRepository.class);
    assets = mock(AssetRepository.class);
    drones = mock(DroneRepository.class);
    userAccess = mock(UserAccess.class);
    weatherPort = mock(WeatherForecastPort.class);
    service = new WeatherSuitabilityService(inspections, assets, drones, userAccess, weatherPort);

    when(userAccess.findActiveUser(actorId))
        .thenReturn(Optional.of(new UserAccess.ActiveUser(actorId, Set.of(Roles.INSPECTOR), "P")));
    Inspection insp = mock(Inspection.class);
    when(insp.getId()).thenReturn(inspectionId);
    when(insp.getAssetId()).thenReturn(assetId);
    when(insp.getDroneId()).thenReturn(droneId);
    when(insp.getInspectorId()).thenReturn(actorId);
    when(inspections.findById(inspectionId)).thenReturn(Optional.of(insp));

    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Bridge");
    when(asset.getLatitude()).thenReturn(BigDecimal.valueOf(10.7789));
    when(asset.getLongitude()).thenReturn(BigDecimal.valueOf(106.7082));
    when(assets.findById(assetId)).thenReturn(Optional.of(asset));

    Drone drone = mock(Drone.class);
    when(drone.getId()).thenReturn(droneId);
    when(drone.getManufacturer()).thenReturn("DJI");
    when(drone.getModel()).thenReturn("M300 RTK");
    when(drone.getMaxWindResistanceMps()).thenReturn(BigDecimal.valueOf(12.0));
    when(drones.findById(droneId)).thenReturn(Optional.of(drone));
  }

  @Test
  void evaluatesSafeCautionAndUnsafeEnvelopesAgainstDroneWindLimit() {
    when(weatherPort.fetchCurrentWeather(BigDecimal.valueOf(10.7789), BigDecimal.valueOf(106.7082)))
        .thenReturn(
            new WeatherForecastPort.CurrentWeatherSnapshot(
                Instant.now(),
                29.0,
                31.0,
                65,
                5.0,
                7.0,
                120,
                0.0,
                20,
                10.0,
                1,
                "Partly cloudy",
                "Open-Meteo",
                true));
    var safe = service.evaluateCurrentWeather(actorId, inspectionId);
    assertThat(safe.verdict()).isEqualTo("SAFE");
    assertThat(safe.reasons()).isEmpty();

    when(weatherPort.fetchCurrentWeather(BigDecimal.valueOf(10.7789), BigDecimal.valueOf(106.7082)))
        .thenReturn(
            new WeatherForecastPort.CurrentWeatherSnapshot(
                Instant.now(),
                29.0,
                31.0,
                80,
                9.2,
                10.5,
                120,
                0.0,
                50,
                4.0,
                2,
                "Partly cloudy",
                "Open-Meteo",
                true));
    var caution = service.evaluateCurrentWeather(actorId, inspectionId);
    assertThat(caution.verdict()).isEqualTo("CAUTION");
    assertThat(caution.reasons()).isNotEmpty();

    when(weatherPort.fetchCurrentWeather(BigDecimal.valueOf(10.7789), BigDecimal.valueOf(106.7082)))
        .thenReturn(
            new WeatherForecastPort.CurrentWeatherSnapshot(
                Instant.now(),
                28.0,
                30.0,
                92,
                13.0,
                16.0,
                180,
                3.2,
                95,
                1.0,
                95,
                "Thunderstorm",
                "Open-Meteo",
                true));
    var unsafe = service.evaluateCurrentWeather(actorId, inspectionId);
    assertThat(unsafe.verdict()).isEqualTo("UNSAFE");
    assertThat(unsafe.reasons()).hasSizeGreaterThanOrEqualTo(3);
  }

  @Test
  void handlesUnauthorizedActorMissingInspectionMissingGpsAndAssumedDroneWind() {
    UUID strangerId = UUID.randomUUID();
    when(userAccess.findActiveUser(strangerId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(strangerId, Set.of(Roles.CUSTOMER), "Other")));
    assertThatThrownBy(() -> service.evaluateCurrentWeather(strangerId, inspectionId))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> service.evaluateCurrentWeather(actorId, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);

    Asset noGps = mock(Asset.class);
    when(noGps.getId()).thenReturn(assetId);
    when(noGps.getName()).thenReturn("No GPS");
    when(assets.findById(assetId)).thenReturn(Optional.of(noGps));
    when(drones.findById(droneId)).thenReturn(Optional.empty());
    var missingGps = service.evaluateCurrentWeather(actorId, inspectionId);
    assertThat(missingGps.verdict()).isEqualTo("CAUTION");
    assertThat(missingGps.droneWindLimitAssumed()).isTrue();
  }
}
