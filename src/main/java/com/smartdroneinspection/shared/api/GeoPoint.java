package com.smartdroneinspection.shared.api;

import java.math.BigDecimal;

/** Immutable WGS84 geographic vertex in decimal degrees. */
public record GeoPoint(double latitude, double longitude) {

  public GeoPoint {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("Latitude must be between -90 and 90");
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("Longitude must be between -180 and 180");
    }
  }

  public static GeoPoint of(BigDecimal latitude, BigDecimal longitude) {
    if (latitude == null || longitude == null) {
      throw new IllegalArgumentException("Coordinates must not be null");
    }
    return new GeoPoint(latitude.doubleValue(), longitude.doubleValue());
  }
}
