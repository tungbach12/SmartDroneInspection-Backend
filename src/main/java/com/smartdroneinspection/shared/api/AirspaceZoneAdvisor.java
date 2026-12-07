package com.smartdroneinspection.shared.api;

import java.math.BigDecimal;
import java.util.List;

/** Shared port exposing airspace classification and ceiling rules across modules. */
public interface AirspaceZoneAdvisor {

  record AirspaceZoneGeometry(
      String code,
      String name,
      String zoneType,
      String authority,
      int maxAltitudeMeters,
      List<GeoPoint> polygonCoordinates,
      BigDecimal centerLatitude,
      BigDecimal centerLongitude,
      int radiusMeters) {}

  record AirspaceProximityAssessment(
      boolean insideNoFlyZone,
      boolean withinBuffer,
      boolean insideRestrictedZone,
      Double distanceToNearestNoFlyMeters,
      String zoneCode,
      String zoneName,
      String zoneType,
      String authority) {}

  AirspaceZoneInfo evaluateZone(BigDecimal latitude, BigDecimal longitude);

  default List<AirspaceZoneGeometry> listActiveZones() {
    return List.of();
  }

  default AirspaceProximityAssessment evaluateTelemetryPoint(
      BigDecimal latitude, BigDecimal longitude, double proximityBufferMeters) {
    AirspaceZoneInfo info = evaluateZone(latitude, longitude);
    boolean insideNoFly = info != null && info.status() == CustomerAirspaceStatus.NO_FLY_ZONE;
    boolean insideRestricted =
        info != null && info.status() == CustomerAirspaceStatus.RESTRICTED_ZONE;
    return new AirspaceProximityAssessment(
        insideNoFly,
        false,
        insideRestricted,
        insideNoFly ? 0.0 : null,
        info != null ? info.zoneCode() : null,
        info != null ? info.zoneName() : null,
        info != null && info.status() != null ? info.status().name() : null,
        info != null ? info.authority() : null);
  }
}
