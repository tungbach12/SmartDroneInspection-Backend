package com.smartdroneinspection.assets.api.dto.response;

import com.smartdroneinspection.shared.api.GeoPoint;
import java.math.BigDecimal;
import java.util.List;

public record AirspaceEvaluationResponse(
    BigDecimal latitude,
    BigDecimal longitude,
    String classification,
    String messageCode,
    String advisoryMessage,
    String portalUrl,
    List<AirspaceZoneResponse> matchingZones,
    List<AirspaceZoneResponse> nearbyZones,
    List<GeoPoint> boundaryPolygon) {
  public AirspaceEvaluationResponse {
    matchingZones = matchingZones == null ? List.of() : List.copyOf(matchingZones);
    nearbyZones = nearbyZones == null ? List.of() : List.copyOf(nearbyZones);
    boundaryPolygon = boundaryPolygon == null ? List.of() : List.copyOf(boundaryPolygon);
  }

  public AirspaceEvaluationResponse(
      BigDecimal latitude,
      BigDecimal longitude,
      String classification,
      String messageCode,
      String advisoryMessage,
      String portalUrl,
      List<AirspaceZoneResponse> matchingZones,
      List<AirspaceZoneResponse> nearbyZones) {
    this(
        latitude,
        longitude,
        classification,
        messageCode,
        advisoryMessage,
        portalUrl,
        matchingZones,
        nearbyZones,
        List.of());
  }

  public boolean isClearForCustomerOnboarding() {
    return "CLEAR_ZONE".equals(classification);
  }
}
