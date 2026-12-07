package com.smartdroneinspection.assets.service;

import com.smartdroneinspection.assets.api.dto.response.AirspaceEvaluationResponse;
import com.smartdroneinspection.assets.api.dto.response.AirspaceZoneResponse;
import com.smartdroneinspection.assets.domain.AirspaceZone;
import com.smartdroneinspection.assets.repository.AirspaceZoneRepository;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor.AirspaceProximityAssessment;
import com.smartdroneinspection.shared.api.GeoPoint;
import com.smartdroneinspection.shared.api.PolygonGeometry;
import com.smartdroneinspection.shared.exception.BusinessException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Advisory airspace and no-fly zone evaluation aligned with Decision 18/2020/QĐ-TTg, Law on
 * People's Air Defence 2024, Decree 288/2025/NĐ-CP, and {@code cambay.mod.gov.vn}.
 *
 * <p>Informational airspace lookups assist mission planning and surface {@code MSG28} warnings when
 * an asset or planned flight falls inside a prohibited or restricted zone; they never substitute
 * for an official aviation flight permit.
 */
@Service
public class AirspaceAdvisoryService {

  public static final String PORTAL_URL = "https://cambay.mod.gov.vn";
  public static final String MSG28_CODE = "MSG28";
  public static final String CLEAR_CODE = "AIRSPACE_CLEAR";
  public static final String MSG28_TEXT =
      "A possible restriction is indicated. Verify current applicable authority permission; this lookup is not a flight permit.";
  public static final String CLEAR_TEXT =
      "Coordinates are outside published static no-fly and restricted zones. Verify current NOTAM and authority permission before flight; this lookup is not a flight permit.";

  private static final double EARTH_RADIUS_METERS = 6_371_000.0;
  private static final long NEARBY_BUFFER_METERS = 5_000L;
  private static final int MAX_BQP_NEARBY_ZONES = 20;
  private static final int DEFAULT_BBOX_LIMIT = 200;
  private static final int MAX_BBOX_LIMIT = 500;

  private final AirspaceZoneRepository zoneRepository;

  public AirspaceAdvisoryService() {
    this(null);
  }

  @Autowired
  public AirspaceAdvisoryService(AirspaceZoneRepository zoneRepository) {
    this.zoneRepository = zoneRepository;
  }

  private static List<GeoPoint> pts(double... latLonPairs) {
    java.util.ArrayList<GeoPoint> list = new java.util.ArrayList<>(latLonPairs.length / 2);
    for (int i = 0; i + 1 < latLonPairs.length; i += 2) {
      list.add(new GeoPoint(latLonPairs[i], latLonPairs[i + 1]));
    }
    return List.copyOf(list);
  }

  private static final List<AirspaceZoneResponse> PUBLISHED_ZONES =
      List.of(
          new AirspaceZoneResponse(
              "VN-NFZ-SGN-TSN-CORE",
              "Cảng HKQT Tân Sơn Nhất — Vùng Cấm Bay Tuyệt Đối",
              "TP. Hồ Chí Minh",
              "NO_FLY_ZONE",
              BigDecimal.valueOf(10.8188),
              BigDecimal.valueOf(106.6519),
              3500,
              0,
              "Cục Tác chiến - Bộ Tổng Tham mưu (Bộ Quốc phòng)",
              "Quyết định 18/2020/QĐ-TTg & Nghị định 288/2025/NĐ-CP",
              "Khu vực đường băng và vùng phụ cận trực tiếp sân bay quốc tế Tân Sơn Nhất.",
              null,
              "POLYGON",
              pts(
                  10.827817,
                  106.581530,
                  10.866724,
                  106.703437,
                  10.809783,
                  106.722272,
                  10.770876,
                  106.600363)),
          new AirspaceZoneResponse(
              "VN-RES-SGN-TSN-CTR",
              "Vùng Kiểm Soát Tiếp Cận Tân Sơn Nhất (CTR)",
              "TP. Hồ Chí Minh",
              "RESTRICTED_ZONE",
              BigDecimal.valueOf(10.8188),
              BigDecimal.valueOf(106.6519),
              8000,
              50,
              "Cục Tác chiến & Sư đoàn Không quân 370",
              "Quyết định 18/2020/QĐ-TTg & Luật Phòng không nhân dân 2024",
              "Hành lang tiếp cận hạ cánh sân bay Tân Sơn Nhất; bắt buộc có giấy phép hiệp đồng tác chiến.",
              null,
              "POLYGON",
              pts(
                  10.828217,
                  106.533252,
                  10.894914,
                  106.742250,
                  10.809383,
                  106.770548,
                  10.742686,
                  106.561550)),
          new AirspaceZoneResponse(
              "VN-NFZ-SGN-GOV-CORE",
              "Khu Trung Tâm Hành Chính - Dinh Độc Lập & Quân Khu 7",
              "TP. Hồ Chí Minh",
              "NO_FLY_ZONE",
              BigDecimal.valueOf(10.7769),
              BigDecimal.valueOf(106.6953),
              1100,
              0,
              "Bộ Tư lệnh TP. Hồ Chí Minh",
              "Quyết định 18/2020/QĐ-TTg & Nghị định 288/2025/NĐ-CP",
              "Khu vực cơ quan trọng yếu, Dinh Độc Lập và trụ sở quốc phòng trung tâm Quận 1.",
              null,
              "POLYGON",
              pts(
                  10.7832, 106.6936, 10.7794, 106.7008, 10.7736, 106.7002, 10.7714, 106.6948,
                  10.7752, 106.6882, 10.7810, 106.6894)),
          new AirspaceZoneResponse(
              "VN-RES-SGN-SAIGON-RIVER",
              "Hành Lang An Toàn Hàng Không & Cầu Trọng Điểm Sông Sài Gòn",
              "TP. Hồ Chí Minh",
              "RESTRICTED_ZONE",
              BigDecimal.valueOf(10.7789),
              BigDecimal.valueOf(106.7082),
              2200,
              120,
              "Bộ Tư lệnh TP. Hồ Chí Minh",
              "Nghị định 288/2025/NĐ-CP (Khu vực hạn chế bay đô thị)",
              "Khu vực cầu Thủ Thiêm, cầu Ba Son và luồng tàu thủy sông Sài Gòn; yêu cầu giấy phép bay hợp lệ trước khi vận hành.",
              null,
              "POLYGON",
              pts(
                  10.7915, 106.7168, 10.7898, 106.7235, 10.7826, 106.7145, 10.7720, 106.7142,
                  10.7638, 106.7148, 10.7632, 106.7065, 10.7735, 106.7042, 10.7830, 106.7052)),
          new AirspaceZoneResponse(
              "VN-RES-SGN-CATLAI-500KV",
              "Hành Lang Bảo Vệ Lưới Điện Cao Thế 500kV & Cảng Cát Lái",
              "TP. Hồ Chí Minh",
              "RESTRICTED_ZONE",
              BigDecimal.valueOf(10.7615),
              BigDecimal.valueOf(106.7754),
              1800,
              100,
              "Bộ Tư lệnh TP.HCM & Đơn vị Quản lý Lưới điện",
              "Nghị định 288/2025/NĐ-CP & Quy định an toàn hành lang lưới điện cao áp",
              "Hành lang trạm và trụ vượt sông 500kV Cát Lái; yêu cầu giấy phép bay và phương án chống nhiễu từ trường.",
              null,
              "POLYGON",
              pts(10.7685, 106.7625, 10.7742, 106.7918, 10.7618, 106.7945, 10.7545, 106.7652)),
          new AirspaceZoneResponse(
              "VN-NFZ-HAN-BADINH",
              "Khu Vực Cấm Bay Đặc Biệt Ba Đình - Trung Tâm Chính Trị Quốc Gia",
              "Hà Nội",
              "NO_FLY_ZONE",
              BigDecimal.valueOf(21.0369),
              BigDecimal.valueOf(105.8342),
              2500,
              0,
              "Cục Tác chiến - Bộ Tổng Tham mưu (Bộ Quốc phòng)",
              "Quyết định 18/2020/QĐ-TTg & Luật Phòng không nhân dân 2024",
              "Khu vực Lăng Chủ tịch Hồ Chí Minh, Tòa nhà Quốc hội, Phủ Chủ tịch và trụ sở Bộ Quốc phòng.",
              null,
              "POLYGON",
              pts(
                  21.0455, 105.8260, 21.0468, 105.8385, 21.0385, 105.8442, 21.0288, 105.8425,
                  21.0278, 105.8275, 21.0365, 105.8228)),
          new AirspaceZoneResponse(
              "VN-NFZ-HAN-NOIBAI-CORE",
              "Cảng HKQT Nội Bài — Vùng Cấm Bay Tuyệt Đối",
              "Hà Nội",
              "NO_FLY_ZONE",
              BigDecimal.valueOf(21.2187),
              BigDecimal.valueOf(105.8042),
              4000,
              0,
              "Cục Tác chiến & Sư đoàn Không quân 371",
              "Quyết định 18/2020/QĐ-TTg",
              "Khu vực đường cất hạ cánh và đài chỉ huy Cảng hàng không quốc tế Nội Bài.",
              null,
              "POLYGON",
              pts(21.2614, 105.7490, 21.2183, 105.8758, 21.1760, 105.8594, 21.2191, 105.7326)),
          new AirspaceZoneResponse(
              "VN-NFZ-DAD-AIRPORT-CORE",
              "Cảng HKQT Đà Nẵng & Khu Quân Sự Sư Đoàn 372",
              "Đà Nẵng",
              "NO_FLY_ZONE",
              BigDecimal.valueOf(16.0539),
              BigDecimal.valueOf(108.1994),
              3500,
              0,
              "Cục Tác chiến & Sư đoàn Không quân 372",
              "Quyết định 18/2020/QĐ-TTg & Nghị định 288/2025/NĐ-CP",
              "Khu vực sân bay hỗn hợp dân sự - quân sự Đà Nẵng.",
              null,
              "POLYGON",
              pts(16.0901, 108.1792, 16.0930, 108.2127, 16.0177, 108.2196, 16.0148, 108.1861)));

  public List<AirspaceZoneResponse> listZones() {
    if (zoneRepository != null) {
      List<AirspaceZone> dbZones = zoneRepository.findByActiveTrueOrderByCodeAsc();
      if (!dbZones.isEmpty()) {
        return dbZones.stream().map(AirspaceAdvisoryService::toZoneResponse).toList();
      }
    }
    return PUBLISHED_ZONES.stream().map(AirspaceAdvisoryService::ensurePolygonVertices).toList();
  }

  public List<AirspaceZoneResponse> listZonesInBounds(
      BigDecimal minLat, BigDecimal maxLat, BigDecimal minLon, BigDecimal maxLon, Integer limit) {
    validateBounds(minLat, maxLat, minLon, maxLon);
    int resolvedLimit =
        limit == null ? DEFAULT_BBOX_LIMIT : Math.max(1, Math.min(MAX_BBOX_LIMIT, limit));

    double loLat = minLat.doubleValue();
    double hiLat = maxLat.doubleValue();
    double loLon = minLon.doubleValue();
    double hiLon = maxLon.doubleValue();

    List<AirspaceZoneResponse> combined = new ArrayList<>();
    for (AirspaceZoneResponse curated : listZones()) {
      if (intersectsBounds(curated, loLat, hiLat, loLon, hiLon)) {
        combined.add(curated);
      }
    }

    int remaining = resolvedLimit - combined.size();
    if (remaining > 0) {
      combined.addAll(
          BqpAirspaceIndex.getInstance().findInBounds(loLat, hiLat, loLon, hiLon, remaining));
    }
    return combined.size() > resolvedLimit
        ? List.copyOf(combined.subList(0, resolvedLimit))
        : List.copyOf(combined);
  }

  public AirspaceEvaluationResponse evaluate(BigDecimal latitude, BigDecimal longitude) {
    validateCoordinates(latitude, longitude);
    double lat = latitude.doubleValue();
    double lon = longitude.doubleValue();
    List<BqpAirspaceIndex.ScoredBqpZone> bqpHits =
        BqpAirspaceIndex.getInstance()
            .evaluatePoint(lat, lon, NEARBY_BUFFER_METERS, MAX_BQP_NEARBY_ZONES);
    return scoreAndBuildEvaluation(
        latitude, longitude, zone -> distanceToZoneMeters(zone, lat, lon), bqpHits, List.of());
  }

  public AirspaceEvaluationResponse evaluatePolygon(
      BigDecimal latitude, BigDecimal longitude, List<GeoPoint> boundaryPolygon) {
    if (boundaryPolygon == null || boundaryPolygon.size() < 3) {
      return evaluate(latitude, longitude);
    }
    PolygonGeometry.CentroidAndArea metrics =
        PolygonGeometry.computeCentroidAndArea(boundaryPolygon);
    BigDecimal refLat = latitude != null ? latitude : metrics.latitude();
    BigDecimal refLon = longitude != null ? longitude : metrics.longitude();
    validateCoordinates(refLat, refLon);

    double lat = refLat.doubleValue();
    double lon = refLon.doubleValue();
    List<BqpAirspaceIndex.ScoredBqpZone> bqpHits =
        BqpAirspaceIndex.getInstance()
            .evaluatePolygon(lat, lon, boundaryPolygon, NEARBY_BUFFER_METERS, MAX_BQP_NEARBY_ZONES);
    return scoreAndBuildEvaluation(
        refLat,
        refLon,
        zone ->
            Math.min(
                distanceBetweenZoneAndPolygon(zone, boundaryPolygon),
                distanceToZoneMeters(zone, lat, lon)),
        bqpHits,
        boundaryPolygon);
  }

  private AirspaceEvaluationResponse scoreAndBuildEvaluation(
      BigDecimal refLat,
      BigDecimal refLon,
      ToDoubleFunction<AirspaceZoneResponse> curatedDistanceFn,
      List<BqpAirspaceIndex.ScoredBqpZone> bqpHits,
      List<GeoPoint> boundaryPolygon) {
    record ScoredZone(
        AirspaceZoneResponse zone, boolean curated, long edgeDistance, double centerDistance) {}

    double lat = refLat.doubleValue();
    double lon = refLon.doubleValue();
    List<ScoredZone> allScored = new ArrayList<>();
    for (AirspaceZoneResponse zone : listZones()) {
      long edgeDist = Math.round(curatedDistanceFn.applyAsDouble(zone));
      double centerDist =
          haversineMeters(lat, lon, zone.latitude().doubleValue(), zone.longitude().doubleValue());
      allScored.add(new ScoredZone(zone.withDistanceMeters(edgeDist), true, edgeDist, centerDist));
    }
    for (BqpAirspaceIndex.ScoredBqpZone bqp : bqpHits) {
      allScored.add(new ScoredZone(bqp.zone(), false, bqp.edgeDistanceMeters(), bqp.centerDistM()));
    }

    allScored.sort(
        Comparator.comparingInt((ScoredZone s) -> "NO_FLY_ZONE".equals(s.zone().zoneType()) ? 0 : 1)
            .thenComparingLong(ScoredZone::edgeDistance)
            .thenComparingInt(s -> s.curated() ? 0 : 1)
            .thenComparingDouble(ScoredZone::centerDistance));

    List<AirspaceZoneResponse> matching =
        allScored.stream().filter(s -> s.edgeDistance() == 0L).map(ScoredZone::zone).toList();

    List<AirspaceZoneResponse> nearby =
        allScored.stream()
            .filter(s -> s.edgeDistance() > 0L && s.edgeDistance() <= NEARBY_BUFFER_METERS)
            .map(ScoredZone::zone)
            .toList();

    return buildEvaluationResponse(refLat, refLon, matching, nearby, boundaryPolygon);
  }

  private static boolean intersectsBounds(
      AirspaceZoneResponse zone, double minLat, double maxLat, double minLon, double maxLon) {
    List<GeoPoint> polygon = resolvePolygon(zone);
    if (!polygon.isEmpty()) {
      double zMinLat = Double.POSITIVE_INFINITY;
      double zMaxLat = Double.NEGATIVE_INFINITY;
      double zMinLon = Double.POSITIVE_INFINITY;
      double zMaxLon = Double.NEGATIVE_INFINITY;
      for (GeoPoint p : polygon) {
        zMinLat = Math.min(zMinLat, p.latitude());
        zMaxLat = Math.max(zMaxLat, p.latitude());
        zMinLon = Math.min(zMinLon, p.longitude());
        zMaxLon = Math.max(zMaxLon, p.longitude());
      }
      return zMaxLat >= minLat && zMinLat <= maxLat && zMaxLon >= minLon && zMinLon <= maxLon;
    }
    if (zone.latitude() == null || zone.longitude() == null) {
      return false;
    }
    double zLat = zone.latitude().doubleValue();
    double zLon = zone.longitude().doubleValue();
    return zLat >= minLat && zLat <= maxLat && zLon >= minLon && zLon <= maxLon;
  }

  private static void validateBounds(
      BigDecimal minLat, BigDecimal maxLat, BigDecimal minLon, BigDecimal maxLon) {
    if (minLat == null || maxLat == null || minLon == null || maxLon == null) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "VALIDATION_FAILED",
          "All four bounding box parameters (minLat, maxLat, minLon, maxLon) are required.");
    }
    validateCoordinates(minLat, minLon);
    validateCoordinates(maxLat, maxLon);
    if (minLat.compareTo(maxLat) > 0 || minLon.compareTo(maxLon) > 0) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "VALIDATION_FAILED",
          "Bounding box minLat/minLon must not exceed maxLat/maxLon.");
    }
  }

  private static AirspaceEvaluationResponse buildEvaluationResponse(
      BigDecimal latitude,
      BigDecimal longitude,
      List<AirspaceZoneResponse> matching,
      List<AirspaceZoneResponse> nearby,
      List<GeoPoint> boundaryPolygon) {
    boolean inNoFly = matching.stream().anyMatch(z -> "NO_FLY_ZONE".equals(z.zoneType()));
    boolean inRestricted = !inNoFly && !matching.isEmpty();

    String classification =
        inNoFly ? "NO_FLY_ZONE" : (inRestricted ? "RESTRICTED_ZONE" : "CLEAR_ZONE");
    String messageCode = (inNoFly || inRestricted) ? MSG28_CODE : CLEAR_CODE;
    String advisoryMessage = (inNoFly || inRestricted) ? MSG28_TEXT : CLEAR_TEXT;

    return new AirspaceEvaluationResponse(
        latitude,
        longitude,
        classification,
        messageCode,
        advisoryMessage,
        PORTAL_URL,
        matching,
        nearby,
        boundaryPolygon);
  }

  /**
   * Approximates a structure's outer radius around its pinned center coordinate from its footprint
   * area ({@code sqrt(area / pi)}).
   */
  public static double estimateFootprintRadiusMeters(BigDecimal footprintAreaSquareMeters) {
    if (footprintAreaSquareMeters == null || footprintAreaSquareMeters.doubleValue() <= 0) {
      return 0d;
    }
    return Math.sqrt(footprintAreaSquareMeters.doubleValue() / Math.PI);
  }

  /**
   * Returns the closest adjacent {@code NO_FLY_ZONE} that a structure's estimated footprint
   * perimeter overlaps even when its pinned center lies outside the no-fly boundary.
   */
  public Optional<AirspaceZoneResponse> findFootprintNoFlyOverlap(
      BigDecimal latitude, BigDecimal longitude, BigDecimal footprintAreaSquareMeters) {
    validateCoordinates(latitude, longitude);
    double footprintRadiusMeters = estimateFootprintRadiusMeters(footprintAreaSquareMeters);
    if (footprintRadiusMeters <= 0d) {
      return Optional.empty();
    }
    double lat = latitude.doubleValue();
    double lon = longitude.doubleValue();
    Optional<AirspaceZoneResponse> curated =
        listZones().stream()
            .filter(zone -> "NO_FLY_ZONE".equals(zone.zoneType()))
            .map(
                zone -> {
                  double dist = distanceToZoneMeters(zone, lat, lon);
                  return zone.withDistanceMeters(Math.round(dist));
                })
            .filter(zone -> distanceToZoneMeters(zone, lat, lon) <= footprintRadiusMeters)
            .min(Comparator.comparingLong(AirspaceZoneResponse::distanceMeters));
    if (curated.isPresent()) {
      return curated;
    }
    long searchMeters =
        Math.max(NEARBY_BUFFER_METERS, Math.round(Math.ceil(footprintRadiusMeters)));
    return BqpAirspaceIndex.getInstance().evaluatePoint(lat, lon, searchMeters, 10).stream()
        .filter(
            hit ->
                "NO_FLY_ZONE".equals(hit.zone().zoneType())
                    && hit.edgeDistanceMeters() <= footprintRadiusMeters)
        .min(Comparator.comparingLong(BqpAirspaceIndex.ScoredBqpZone::edgeDistanceMeters))
        .map(BqpAirspaceIndex.ScoredBqpZone::zone);
  }

  public Optional<AirspaceZoneResponse> findPolygonNoFlyOverlap(List<GeoPoint> polygon) {
    if (polygon == null || polygon.size() < 3) {
      return Optional.empty();
    }
    Optional<AirspaceZoneResponse> curated =
        listZones().stream()
            .filter(zone -> "NO_FLY_ZONE".equals(zone.zoneType()))
            .filter(zone -> distanceBetweenZoneAndPolygon(zone, polygon) <= 0.0)
            .findFirst();
    if (curated.isPresent()) {
      return curated;
    }
    PolygonGeometry.CentroidAndArea metrics = PolygonGeometry.computeCentroidAndArea(polygon);
    return BqpAirspaceIndex.getInstance()
        .evaluatePolygon(
            metrics.latitude().doubleValue(), metrics.longitude().doubleValue(), polygon, 0L, 0)
        .stream()
        .filter(
            hit -> "NO_FLY_ZONE".equals(hit.zone().zoneType()) && hit.edgeDistanceMeters() == 0L)
        .map(BqpAirspaceIndex.ScoredBqpZone::zone)
        .findFirst();
  }

  /**
   * Evaluates live drone telemetry coordinates against both curated polygons/circles and the 18,716
   * official {@code cambay.mod.gov.vn} BQP vector polygons for <= buffer warnings.
   */
  public AirspaceProximityAssessment evaluateTelemetryPoint(
      BigDecimal latitude, BigDecimal longitude, double proximityBufferMeters) {
    if (latitude == null || longitude == null) {
      return new AirspaceProximityAssessment(false, false, false, null, null, null, null, null);
    }
    long searchMeters = Math.max(500L, Math.round(Math.ceil(proximityBufferMeters)));
    return evaluateTelemetryAgainstZones(
        latitude.doubleValue(),
        longitude.doubleValue(),
        proximityBufferMeters,
        listZones(),
        findBqpTelemetryHits(latitude.doubleValue(), longitude.doubleValue(), searchMeters));
  }

  List<BqpAirspaceIndex.ScoredBqpZone> findBqpTelemetryHits(
      double lat, double lon, long maxBufferMeters) {
    return BqpAirspaceIndex.getInstance()
        .evaluatePoint(lat, lon, maxBufferMeters, MAX_BQP_NEARBY_ZONES);
  }

  public static AirspaceProximityAssessment evaluateTelemetryAgainstZones(
      double lat,
      double lon,
      double proximityBufferMeters,
      List<AirspaceZoneResponse> curatedZones,
      List<BqpAirspaceIndex.ScoredBqpZone> bqpHits) {
    AirspaceZoneResponse nearestNoFly = null;
    double nearestNoFlyDist = Double.POSITIVE_INFINITY;
    AirspaceZoneResponse matchingRestricted = null;

    if (curatedZones != null) {
      for (AirspaceZoneResponse zone : curatedZones) {
        double dist = distanceToZoneMeters(zone, lat, lon);
        if ("NO_FLY_ZONE".equals(zone.zoneType())) {
          if (dist < nearestNoFlyDist) {
            nearestNoFlyDist = dist;
            nearestNoFly = zone;
          }
        } else if ("RESTRICTED_ZONE".equals(zone.zoneType())
            && dist <= 0.0
            && matchingRestricted == null) {
          matchingRestricted = zone;
        }
      }
    }

    if (bqpHits != null) {
      for (BqpAirspaceIndex.ScoredBqpZone hit : bqpHits) {
        AirspaceZoneResponse zone = hit.zone();
        double dist = hit.exactDistanceMeters();
        if ("NO_FLY_ZONE".equals(zone.zoneType())) {
          if (dist < nearestNoFlyDist) {
            nearestNoFlyDist = dist;
            nearestNoFly = zone;
          }
        } else if ("RESTRICTED_ZONE".equals(zone.zoneType())
            && dist <= 0.0
            && matchingRestricted == null) {
          matchingRestricted = zone;
        }
      }
    }

    if (nearestNoFly != null && nearestNoFlyDist <= 0.0) {
      return new AirspaceProximityAssessment(
          true,
          true,
          matchingRestricted != null,
          0.0,
          nearestNoFly.code(),
          nearestNoFly.name(),
          nearestNoFly.zoneType(),
          nearestNoFly.authority());
    }
    if (nearestNoFly != null && nearestNoFlyDist <= proximityBufferMeters) {
      return new AirspaceProximityAssessment(
          false,
          true,
          matchingRestricted != null,
          Math.round(nearestNoFlyDist * 100.0) / 100.0,
          nearestNoFly.code(),
          nearestNoFly.name(),
          nearestNoFly.zoneType(),
          nearestNoFly.authority());
    }
    if (matchingRestricted != null) {
      return new AirspaceProximityAssessment(
          false,
          false,
          true,
          Double.isFinite(nearestNoFlyDist) ? Math.round(nearestNoFlyDist * 100.0) / 100.0 : null,
          matchingRestricted.code(),
          matchingRestricted.name(),
          matchingRestricted.zoneType(),
          matchingRestricted.authority());
    }
    return new AirspaceProximityAssessment(
        false,
        false,
        false,
        Double.isFinite(nearestNoFlyDist) ? Math.round(nearestNoFlyDist * 100.0) / 100.0 : null,
        nearestNoFly != null ? nearestNoFly.code() : null,
        nearestNoFly != null ? nearestNoFly.name() : null,
        "CLEAR_ZONE",
        nearestNoFly != null ? nearestNoFly.authority() : null);
  }

  public static double distanceToZoneMeters(AirspaceZoneResponse zone, double lat, double lon) {
    List<GeoPoint> polygon = resolvePolygon(zone);
    if (polygon.size() >= 3) {
      return PolygonGeometry.distanceMetersToBoundary(polygon, lat, lon);
    }
    double centerDist =
        haversineMeters(lat, lon, zone.latitude().doubleValue(), zone.longitude().doubleValue());
    return Math.max(0.0, centerDist - zone.radiusMeters());
  }

  private static double distanceBetweenZoneAndPolygon(
      AirspaceZoneResponse zone, List<GeoPoint> polygon) {
    List<GeoPoint> zonePoly = resolvePolygon(zone);
    if (zonePoly.size() >= 3) {
      return PolygonGeometry.minimumDistanceBetweenPolygons(zonePoly, polygon);
    }
    return Math.max(
        0.0,
        PolygonGeometry.distanceMetersToBoundary(
                polygon, zone.latitude().doubleValue(), zone.longitude().doubleValue())
            - zone.radiusMeters());
  }

  private static List<GeoPoint> resolvePolygon(AirspaceZoneResponse zone) {
    if (zone.polygonCoordinates() != null && zone.polygonCoordinates().size() >= 3) {
      return zone.polygonCoordinates();
    }
    if (zone.latitude() != null && zone.longitude() != null && zone.radiusMeters() > 0) {
      return PolygonGeometry.regularPolygonFromCircle(
          zone.latitude().doubleValue(), zone.longitude().doubleValue(), zone.radiusMeters(), 16);
    }
    return List.of();
  }

  private static AirspaceZoneResponse ensurePolygonVertices(AirspaceZoneResponse zone) {
    if (zone.polygonCoordinates() != null && zone.polygonCoordinates().size() >= 3) {
      return zone;
    }
    return new AirspaceZoneResponse(
        zone.code(),
        zone.name(),
        zone.region(),
        zone.zoneType(),
        zone.latitude(),
        zone.longitude(),
        zone.radiusMeters(),
        zone.maxAltitudeMetersAgl(),
        zone.authority(),
        zone.legalBasis(),
        zone.description(),
        zone.distanceMeters(),
        "POLYGON",
        resolvePolygon(zone));
  }

  private static AirspaceZoneResponse toZoneResponse(AirspaceZone entity) {
    List<GeoPoint> polygon = entity.getPolygonCoordinates();
    if (polygon.size() < 3 && entity.getRadiusMeters() > 0) {
      polygon =
          PolygonGeometry.regularPolygonFromCircle(
              entity.getCenterLatitude().doubleValue(),
              entity.getCenterLongitude().doubleValue(),
              entity.getRadiusMeters(),
              16);
    }
    return new AirspaceZoneResponse(
        entity.getCode(),
        entity.getName(),
        entity.getRegion(),
        entity.getZoneType(),
        entity.getCenterLatitude(),
        entity.getCenterLongitude(),
        entity.getRadiusMeters(),
        entity.getMaxAltitudeMetersAgl(),
        entity.getAuthority(),
        entity.getLegalBasis(),
        entity.getDescription(),
        null,
        entity.getGeometryType(),
        polygon);
  }

  private static void validateCoordinates(BigDecimal latitude, BigDecimal longitude) {
    if (latitude == null || longitude == null) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "VALIDATION_FAILED",
          "Both latitude and longitude are required to evaluate airspace.");
    }
    if (latitude.compareTo(BigDecimal.valueOf(-90)) < 0
        || latitude.compareTo(BigDecimal.valueOf(90)) > 0) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Latitude must be between -90 and 90.");
    }
    if (longitude.compareTo(BigDecimal.valueOf(-180)) < 0
        || longitude.compareTo(BigDecimal.valueOf(180)) > 0) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Longitude must be between -180 and 180.");
    }
  }

  private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2)
                * Math.sin(dLon / 2);
    double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    return EARTH_RADIUS_METERS * c;
  }
}
