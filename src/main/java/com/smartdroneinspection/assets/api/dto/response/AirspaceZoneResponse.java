package com.smartdroneinspection.assets.api.dto.response;

import com.smartdroneinspection.shared.api.GeoPoint;
import java.math.BigDecimal;
import java.util.List;

public record AirspaceZoneResponse(
    String code,
    String name,
    String region,
    String zoneType,
    BigDecimal latitude,
    BigDecimal longitude,
    int radiusMeters,
    int maxAltitudeMetersAgl,
    String authority,
    String legalBasis,
    String description,
    Long distanceMeters,
    String geometryType,
    List<GeoPoint> polygonCoordinates) {

  public AirspaceZoneResponse {
    geometryType = geometryType == null || geometryType.isBlank() ? "POLYGON" : geometryType;
    polygonCoordinates = polygonCoordinates == null ? List.of() : List.copyOf(polygonCoordinates);
  }

  public AirspaceZoneResponse(
      String code,
      String name,
      String region,
      String zoneType,
      BigDecimal latitude,
      BigDecimal longitude,
      int radiusMeters,
      int maxAltitudeMetersAgl,
      String authority,
      String legalBasis,
      String description,
      Long distanceMeters) {
    this(
        code,
        name,
        region,
        zoneType,
        latitude,
        longitude,
        radiusMeters,
        maxAltitudeMetersAgl,
        authority,
        legalBasis,
        description,
        distanceMeters,
        "POLYGON",
        List.of());
  }

  public AirspaceZoneResponse withDistanceMeters(long computedDistanceMeters) {
    return new AirspaceZoneResponse(
        code,
        name,
        region,
        zoneType,
        latitude,
        longitude,
        radiusMeters,
        maxAltitudeMetersAgl,
        authority,
        legalBasis,
        description,
        computedDistanceMeters,
        geometryType,
        polygonCoordinates);
  }
}
