package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.inspections.api.dto.response.WeatherSuitabilityResponse;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.spi.WeatherForecastPort;
import com.smartdroneinspection.inspections.spi.WeatherForecastPort.CurrentWeatherSnapshot;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Evaluates all live meteorological conditions at an inspection site against the assigned drone's
 * wind resistance rating and VLOS operating envelope.
 */
@Service
public class WeatherSuitabilityService {

  static final double DEFAULT_MAX_WIND_RESISTANCE_MPS = 10.0;

  private final InspectionRepository inspections;
  private final AssetRepository assets;
  private final DroneRepository drones;
  private final UserAccess userAccess;
  private final WeatherForecastPort weatherPort;

  public WeatherSuitabilityService(
      InspectionRepository inspections,
      AssetRepository assets,
      DroneRepository drones,
      UserAccess userAccess,
      WeatherForecastPort weatherPort) {
    this.inspections = inspections;
    this.assets = assets;
    this.drones = drones;
    this.userAccess = userAccess;
    this.weatherPort = weatherPort;
  }

  @Autowired
  public WeatherSuitabilityService(
      InspectionRepository inspections,
      AssetRepository assets,
      DroneRepository drones,
      UserAccess userAccess,
      ObjectProvider<WeatherForecastPort> weatherPortProvider) {
    this(
        inspections,
        assets,
        drones,
        userAccess,
        weatherPortProvider != null ? weatherPortProvider.getIfAvailable() : null);
  }

  @Transactional(readOnly = true)
  public WeatherSuitabilityResponse evaluateCurrentWeather(UUID actorId, UUID inspectionId) {
    UserAccess.ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .orElseThrow(
                () ->
                    new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not active"));
    Inspection inspection =
        inspections
            .findById(inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "NOT_FOUND", "Inspection not found"));

    boolean privileged = actor.hasRole(Roles.ADMIN) || actor.hasRole(Roles.MANAGER);
    boolean assignedInspector =
        actor.hasRole(Roles.INSPECTOR) && actor.id().equals(inspection.getInspectorId());
    boolean owningCustomer =
        actor.hasRole(Roles.CUSTOMER) && actor.id().equals(inspection.getOwnerCustomerId());
    if (!privileged && !assignedInspector && !owningCustomer) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN,
          "FORBIDDEN",
          "Not authorized to view weather suitability for this inspection");
    }

    Asset asset = assets.findById(inspection.getAssetId()).orElse(null);
    Drone drone =
        inspection.getDroneId() != null
            ? drones.findById(inspection.getDroneId()).orElse(null)
            : null;

    Double maxWind =
        drone != null && drone.getMaxWindResistanceMps() != null
            ? drone.getMaxWindResistanceMps().doubleValue()
            : DEFAULT_MAX_WIND_RESISTANCE_MPS;
    boolean windLimitAssumed = drone == null || drone.getMaxWindResistanceMps() == null;
    String droneLabel =
        drone != null
            ? ((drone.getManufacturer() != null ? drone.getManufacturer() + " " : "")
                    + (drone.getModel() != null ? drone.getModel() : ""))
                .trim()
            : null;

    if (asset == null || asset.getLatitude() == null || asset.getLongitude() == null) {
      return new WeatherSuitabilityResponse(
          inspectionId,
          inspection.getAssetId(),
          asset != null ? asset.getName() : null,
          null,
          null,
          inspection.getDroneId(),
          droneLabel,
          maxWind,
          windLimitAssumed,
          "CAUTION",
          List.of("Asset GPS coordinates missing"),
          null);
    }

    CurrentWeatherSnapshot snapshot =
        weatherPort != null
            ? weatherPort.fetchCurrentWeather(asset.getLatitude(), asset.getLongitude())
            : null;
    if (snapshot == null || !snapshot.liveAvailable()) {
      return new WeatherSuitabilityResponse(
          inspectionId,
          asset.getId(),
          asset.getName(),
          asset.getLatitude(),
          asset.getLongitude(),
          inspection.getDroneId(),
          droneLabel,
          maxWind,
          windLimitAssumed,
          "CAUTION",
          List.of("Live weather feed unavailable — verify site conditions visually"),
          snapshot);
    }

    List<String> unsafeReasons = new ArrayList<>();
    List<String> cautionReasons = new ArrayList<>();

    // 1. Sustained wind speed & gusts vs drone max wind resistance
    Double wind = snapshot.windSpeedMs();
    Double gusts = snapshot.windGustsMs();
    if (wind != null) {
      if (wind >= maxWind) {
        unsafeReasons.add(String.format("Wind %.1f m/s >= limit %.1f m/s", wind, maxWind));
      } else if (wind >= maxWind * 0.70) {
        cautionReasons.add(
            String.format("Wind %.1f m/s approaching limit %.1f m/s", wind, maxWind));
      }
    }
    if (gusts != null) {
      if (gusts >= maxWind * 1.15) {
        unsafeReasons.add(String.format("Gusts %.1f m/s exceed safe limit", gusts));
      } else if (gusts >= maxWind * 0.90) {
        cautionReasons.add(String.format("Gusts %.1f m/s high for aircraft", gusts));
      }
    }

    // 2. Precipitation & WMO storm codes
    Double precip = snapshot.precipitationMm();
    Integer wmo = snapshot.wmoWeatherCode();
    if ((precip != null && precip > 0.5)
        || (wmo != null
            && (wmo >= 95
                || (wmo >= 80 && wmo <= 86)
                || wmo == 63
                || wmo == 65
                || wmo == 66
                || wmo == 67))) {
      unsafeReasons.add(
          snapshot.conditionLabel() != null
              ? snapshot.conditionLabel() + " / precipitation unsafe"
              : "Active precipitation / storm");
    } else if ((precip != null && precip > 0.0)
        || (wmo != null && (wmo == 45 || wmo == 48 || (wmo >= 51 && wmo <= 61)))) {
      cautionReasons.add(
          snapshot.conditionLabel() != null
              ? snapshot.conditionLabel() + " detected"
              : "Light rain / fog detected");
    }

    // 3. VLOS visibility
    Double visKm = snapshot.visibilityKm();
    if (visKm != null) {
      if (visKm < 1.5) {
        unsafeReasons.add(String.format("Visibility %.1f km < 1.5 km", visKm));
      } else if (visKm < 3.0) {
        cautionReasons.add(String.format("Reduced visibility %.1f km", visKm));
      }
    }

    // 4. Operating temperature
    Double tempC = snapshot.temperatureC();
    if (tempC != null) {
      if (tempC < -10.0 || tempC > 45.0) {
        unsafeReasons.add(String.format("Extreme temp %.1f °C", tempC));
      } else if (tempC < 0.0 || tempC > 40.0) {
        cautionReasons.add(String.format("Temp %.1f °C near battery envelope", tempC));
      }
    }

    String verdict;
    List<String> reasons = new ArrayList<>();
    if (!unsafeReasons.isEmpty()) {
      verdict = "UNSAFE";
      reasons.addAll(unsafeReasons);
      reasons.addAll(cautionReasons);
    } else if (!cautionReasons.isEmpty()) {
      verdict = "CAUTION";
      reasons.addAll(cautionReasons);
    } else {
      verdict = "SAFE";
    }

    return new WeatherSuitabilityResponse(
        inspectionId,
        asset.getId(),
        asset.getName(),
        asset.getLatitude(),
        asset.getLongitude(),
        inspection.getDroneId(),
        droneLabel,
        maxWind,
        windLimitAssumed,
        verdict,
        reasons,
        snapshot);
  }
}
