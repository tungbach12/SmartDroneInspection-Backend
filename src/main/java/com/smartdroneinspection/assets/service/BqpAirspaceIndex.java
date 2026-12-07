package com.smartdroneinspection.assets.service;

import com.smartdroneinspection.assets.api.dto.response.AirspaceZoneResponse;
import com.smartdroneinspection.shared.api.GeoPoint;
import com.smartdroneinspection.shared.api.PolygonGeometry;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-memory spatial index over official {@code cambay.mod.gov.vn} ({@code z=0..11}) vector airspace
 * polygons loaded from {@code /airspace/vietnam-cambay-z11.bin.gz}.
 */
final class BqpAirspaceIndex {

  private static final Logger log = LoggerFactory.getLogger(BqpAirspaceIndex.class);

  static final String RESOURCE_PATH = "/airspace/vietnam-cambay-z11.bin.gz";
  private static final int MAGIC_CBZ1 = 0x43425A31;
  private static final int FORMAT_VERSION = 1;
  private static final double COORD_SCALE = 100_000.0;
  private static final double GRID_STEP_DEG = 0.05;
  private static final double METERS_PER_DEG_LAT = 111_319.4908;
  private static final double NEARBY_SEARCH_DEG = 0.05;
  private static final int MAX_DTO_RING_VERTICES = 240;

  record PolygonRings(
      int[] outerLatsE5, int[] outerLonsE5, int[][] holeLatsE5, int[][] holeLonsE5) {}

  record BqpZone(
      int id,
      byte layerId,
      int minLatE5,
      int maxLatE5,
      int minLonE5,
      int maxLonE5,
      int repLatE5,
      int repLonE5,
      PolygonRings[] polygons) {

    double minLat() {
      return minLatE5 / COORD_SCALE;
    }

    double maxLat() {
      return maxLatE5 / COORD_SCALE;
    }

    double minLon() {
      return minLonE5 / COORD_SCALE;
    }

    double maxLon() {
      return maxLonE5 / COORD_SCALE;
    }

    double repLat() {
      return repLatE5 / COORD_SCALE;
    }

    double repLon() {
      return repLonE5 / COORD_SCALE;
    }

    int approxRadiusMeters() {
      double dLatM = (maxLat() - minLat()) * METERS_PER_DEG_LAT * 0.5;
      double cosLat = Math.max(0.1, Math.cos(Math.toRadians((minLat() + maxLat()) * 0.5)));
      double dLonM = (maxLon() - minLon()) * METERS_PER_DEG_LAT * cosLat * 0.5;
      return Math.max(50, (int) Math.round(Math.hypot(dLatM, dLonM)));
    }

    String code() {
      return (layerId == 1 ? "BQP-CB-" : "BQP-HCB-") + id;
    }
  }

  record ScoredBqpZone(
      AirspaceZoneResponse zone,
      long edgeDistanceMeters,
      double exactDistanceMeters,
      double centerDistM) {
    ScoredBqpZone(AirspaceZoneResponse zone, long edgeDistanceMeters, double centerDistM) {
      this(zone, edgeDistanceMeters, edgeDistanceMeters, centerDistM);
    }
  }

  private static final class Holder {
    private static final BqpAirspaceIndex INSTANCE = loadFromClasspath(RESOURCE_PATH);
  }

  private final List<BqpZone> zones;
  private final Map<Long, BqpZone[]> grid;

  private BqpAirspaceIndex(List<BqpZone> zones, Map<Long, BqpZone[]> grid) {
    this.zones = zones;
    this.grid = grid;
  }

  static BqpAirspaceIndex getInstance() {
    return Holder.INSTANCE;
  }

  int size() {
    return zones.size();
  }

  List<ScoredBqpZone> evaluatePoint(double lat, double lon, long maxBufferMeters, int maxNearby) {
    if (zones.isEmpty()) {
      return List.of();
    }
    Set<BqpZone> candidates =
        collectCandidates(
            lat - NEARBY_SEARCH_DEG,
            lat + NEARBY_SEARCH_DEG,
            lon - NEARBY_SEARCH_DEG,
            lon + NEARBY_SEARCH_DEG);
    if (candidates.isEmpty()) {
      return List.of();
    }

    double cosLat = Math.max(0.1, Math.cos(Math.toRadians(lat)));
    List<ScoredBqpZone> hits = new ArrayList<>();
    for (BqpZone zone : candidates) {
      double bboxDist = approxBboxDistanceMeters(zone, lat, lon, cosLat);
      if (bboxDist > maxBufferMeters * 1.15) {
        continue;
      }
      double dist = distancePointToZoneMeters(zone, lat, lon);
      long rounded = dist <= 0.0 ? 0L : Math.max(1L, Math.round(dist));
      if (dist <= maxBufferMeters) {
        double centerDist = haversineMeters(lat, lon, zone.repLat(), zone.repLon());
        hits.add(new ScoredBqpZone(toResponse(zone, rounded), rounded, dist, centerDist));
      }
    }
    return rankAndCap(hits, maxNearby);
  }

  List<ScoredBqpZone> evaluatePolygon(
      double refLat,
      double refLon,
      List<GeoPoint> boundaryPolygon,
      long maxBufferMeters,
      int maxNearby) {
    if (zones.isEmpty() || boundaryPolygon == null || boundaryPolygon.size() < 3) {
      return List.of();
    }
    double pMinLat = Double.POSITIVE_INFINITY;
    double pMaxLat = Double.NEGATIVE_INFINITY;
    double pMinLon = Double.POSITIVE_INFINITY;
    double pMaxLon = Double.NEGATIVE_INFINITY;
    for (GeoPoint pt : boundaryPolygon) {
      pMinLat = Math.min(pMinLat, pt.latitude());
      pMaxLat = Math.max(pMaxLat, pt.latitude());
      pMinLon = Math.min(pMinLon, pt.longitude());
      pMaxLon = Math.max(pMaxLon, pt.longitude());
    }

    double searchMinLat = Math.min(pMinLat, refLat) - NEARBY_SEARCH_DEG;
    double searchMaxLat = Math.max(pMaxLat, refLat) + NEARBY_SEARCH_DEG;
    double searchMinLon = Math.min(pMinLon, refLon) - NEARBY_SEARCH_DEG;
    double searchMaxLon = Math.max(pMaxLon, refLon) + NEARBY_SEARCH_DEG;
    Set<BqpZone> candidates =
        collectCandidates(searchMinLat, searchMaxLat, searchMinLon, searchMaxLon);
    if (candidates.isEmpty()) {
      return List.of();
    }

    double cosLat = Math.max(0.1, Math.cos(Math.toRadians(refLat)));
    List<ScoredBqpZone> hits = new ArrayList<>();
    for (BqpZone zone : candidates) {
      double polyGap = approxBboxGapMeters(zone, pMinLat, pMaxLat, pMinLon, pMaxLon, cosLat);
      double ptGap = approxBboxDistanceMeters(zone, refLat, refLon, cosLat);
      if (Math.min(polyGap, ptGap) > maxBufferMeters * 1.15) {
        continue;
      }
      double dist =
          Math.min(
              distanceBetweenBqpZoneAndPolygon(zone, boundaryPolygon),
              distancePointToZoneMeters(zone, refLat, refLon));
      long rounded = dist <= 0.0 ? 0L : Math.max(1L, Math.round(dist));
      if (dist <= maxBufferMeters) {
        double centerDist = haversineMeters(refLat, refLon, zone.repLat(), zone.repLon());
        hits.add(new ScoredBqpZone(toResponse(zone, rounded), rounded, dist, centerDist));
      }
    }
    return rankAndCap(hits, maxNearby);
  }

  List<AirspaceZoneResponse> findInBounds(
      double minLat, double maxLat, double minLon, double maxLon, int limit) {
    if (zones.isEmpty() || limit <= 0) {
      return List.of();
    }
    Set<BqpZone> candidates = collectCandidates(minLat, maxLat, minLon, maxLon);
    if (candidates.isEmpty()) {
      return List.of();
    }
    double centerLat = (minLat + maxLat) * 0.5;
    double centerLon = (minLon + maxLon) * 0.5;
    return candidates.stream()
        .filter(
            z ->
                z.maxLat() >= minLat
                    && z.minLat() <= maxLat
                    && z.maxLon() >= minLon
                    && z.minLon() <= maxLon)
        .sorted(
            Comparator.comparingInt((BqpZone z) -> z.layerId() == 1 ? 0 : 1)
                .thenComparingDouble(
                    z -> haversineMeters(centerLat, centerLon, z.repLat(), z.repLon())))
        .limit(limit)
        .map(z -> toResponse(z, null))
        .toList();
  }

  private static List<ScoredBqpZone> rankAndCap(List<ScoredBqpZone> hits, int maxNearby) {
    hits.sort(
        Comparator.comparingLong(ScoredBqpZone::edgeDistanceMeters)
            .thenComparingInt(h -> "NO_FLY_ZONE".equals(h.zone().zoneType()) ? 0 : 1)
            .thenComparingDouble(ScoredBqpZone::centerDistM));

    List<ScoredBqpZone> out = new ArrayList<>();
    int nearbyCount = 0;
    for (ScoredBqpZone hit : hits) {
      if (hit.edgeDistanceMeters() == 0L) {
        out.add(hit);
      } else if (nearbyCount < maxNearby) {
        out.add(hit);
        nearbyCount++;
      }
    }
    return List.copyOf(out);
  }

  private Set<BqpZone> collectCandidates(
      double minLat, double maxLat, double minLon, double maxLon) {
    int cMinLat = (int) Math.floor(minLat / GRID_STEP_DEG);
    int cMaxLat = (int) Math.floor(maxLat / GRID_STEP_DEG);
    int cMinLon = (int) Math.floor(minLon / GRID_STEP_DEG);
    int cMaxLon = (int) Math.floor(maxLon / GRID_STEP_DEG);
    Set<BqpZone> result = new HashSet<>();
    for (int cy = cMinLat; cy <= cMaxLat; cy++) {
      for (int cx = cMinLon; cx <= cMaxLon; cx++) {
        BqpZone[] bucket = grid.get(cellKey(cy, cx));
        if (bucket != null) {
          for (BqpZone zone : bucket) {
            result.add(zone);
          }
        }
      }
    }
    return result;
  }

  private static double approxBboxDistanceMeters(
      BqpZone zone, double lat, double lon, double cosLat) {
    double clampLat = Math.max(zone.minLat(), Math.min(zone.maxLat(), lat));
    double clampLon = Math.max(zone.minLon(), Math.min(zone.maxLon(), lon));
    double dLatM = (lat - clampLat) * METERS_PER_DEG_LAT;
    double dLonM = (lon - clampLon) * METERS_PER_DEG_LAT * cosLat;
    return Math.hypot(dLatM, dLonM);
  }

  private static double approxBboxGapMeters(
      BqpZone zone, double pMinLat, double pMaxLat, double pMinLon, double pMaxLon, double cosLat) {
    double dLat = Math.max(0.0, Math.max(zone.minLat() - pMaxLat, pMinLat - zone.maxLat()));
    double dLon = Math.max(0.0, Math.max(zone.minLon() - pMaxLon, pMinLon - zone.maxLon()));
    return Math.hypot(dLat * METERS_PER_DEG_LAT, dLon * METERS_PER_DEG_LAT * cosLat);
  }

  private static double distancePointToZoneMeters(BqpZone zone, double lat, double lon) {
    double minDist = Double.POSITIVE_INFINITY;
    for (PolygonRings poly : zone.polygons()) {
      boolean insideOuter = ringContainsPoint(poly.outerLatsE5(), poly.outerLonsE5(), lat, lon);
      if (insideOuter) {
        boolean insideHole = false;
        double holeDist = Double.POSITIVE_INFINITY;
        for (int h = 0; h < poly.holeLatsE5().length; h++) {
          if (ringContainsPoint(poly.holeLatsE5()[h], poly.holeLonsE5()[h], lat, lon)) {
            insideHole = true;
            holeDist =
                Math.min(
                    holeDist,
                    distancePointToRingMeters(
                        poly.holeLatsE5()[h], poly.holeLonsE5()[h], lat, lon));
          }
        }
        if (!insideHole) {
          return 0.0;
        }
        minDist = Math.min(minDist, holeDist);
      } else {
        minDist =
            Math.min(
                minDist,
                distancePointToRingMeters(poly.outerLatsE5(), poly.outerLonsE5(), lat, lon));
      }
    }
    return minDist;
  }

  private static double distanceBetweenBqpZoneAndPolygon(
      BqpZone zone, List<GeoPoint> boundaryPolygon) {
    double minDist = Double.POSITIVE_INFINITY;
    for (PolygonRings poly : zone.polygons()) {
      List<GeoPoint> outerGeo =
          toGeoPoints(poly.outerLatsE5(), poly.outerLonsE5(), Integer.MAX_VALUE);
      double outerDist = PolygonGeometry.minimumDistanceBetweenPolygons(outerGeo, boundaryPolygon);
      if (outerDist <= 0.0 && poly.holeLatsE5().length > 0) {
        boolean enclosedInHole = false;
        double holeDist = Double.POSITIVE_INFINITY;
        for (int h = 0; h < poly.holeLatsE5().length; h++) {
          int[] hLats = poly.holeLatsE5()[h];
          int[] hLons = poly.holeLonsE5()[h];
          boolean allInside = true;
          for (GeoPoint vertex : boundaryPolygon) {
            if (!ringContainsPoint(hLats, hLons, vertex.latitude(), vertex.longitude())) {
              allInside = false;
              break;
            }
          }
          if (allInside) {
            List<GeoPoint> holeGeo = toGeoPoints(hLats, hLons, Integer.MAX_VALUE);
            boolean edgesCrossHole = false;
            for (int i = 0; i < boundaryPolygon.size() && !edgesCrossHole; i++) {
              GeoPoint a = boundaryPolygon.get(i);
              GeoPoint b = boundaryPolygon.get((i + 1) % boundaryPolygon.size());
              double midLat = (a.latitude() + b.latitude()) * 0.5;
              double midLon = (a.longitude() + b.longitude()) * 0.5;
              if (!ringContainsPoint(hLats, hLons, midLat, midLon)) {
                edgesCrossHole = true;
              }
            }
            if (!edgesCrossHole) {
              enclosedInHole = true;
              holeDist =
                  Math.min(
                      holeDist,
                      PolygonGeometry.minimumDistanceBetweenPolygons(holeGeo, boundaryPolygon));
              break;
            }
          }
        }
        minDist = Math.min(minDist, enclosedInHole ? holeDist : 0.0);
      } else {
        minDist = Math.min(minDist, outerDist);
      }
      if (minDist <= 0.0) {
        return 0.0;
      }
    }
    return minDist;
  }

  private static boolean ringContainsPoint(int[] latsE5, int[] lonsE5, double lat, double lon) {
    int n = latsE5.length;
    if (n < 3) {
      return false;
    }
    boolean inside = false;
    for (int i = 0, j = n - 1; i < n; j = i++) {
      double yi = latsE5[i] / COORD_SCALE;
      double xi = lonsE5[i] / COORD_SCALE;
      double yj = latsE5[j] / COORD_SCALE;
      double xj = lonsE5[j] / COORD_SCALE;
      boolean straddle = (yi > lat) != (yj > lat);
      if (straddle && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) {
        inside = !inside;
      }
    }
    return inside;
  }

  private static double distancePointToRingMeters(
      int[] latsE5, int[] lonsE5, double lat, double lon) {
    int n = latsE5.length;
    if (n < 2) {
      return Double.POSITIVE_INFINITY;
    }
    double cosLat = Math.max(0.1, Math.cos(Math.toRadians(lat)));
    double scaleY = METERS_PER_DEG_LAT;
    double scaleX = METERS_PER_DEG_LAT * cosLat;
    double minDistSq = Double.POSITIVE_INFINITY;
    for (int i = 0, j = n - 1; i < n; j = i++) {
      double ay = ((latsE5[j] / COORD_SCALE) - lat) * scaleY;
      double ax = ((lonsE5[j] / COORD_SCALE) - lon) * scaleX;
      double by = ((latsE5[i] / COORD_SCALE) - lat) * scaleY;
      double bx = ((lonsE5[i] / COORD_SCALE) - lon) * scaleX;
      double abx = bx - ax;
      double aby = by - ay;
      double abLenSq = abx * abx + aby * aby;
      double t =
          abLenSq <= 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, -(ax * abx + ay * aby) / abLenSq));
      double cx = ax + t * abx;
      double cy = ay + t * aby;
      double dSq = cx * cx + cy * cy;
      if (dSq < minDistSq) {
        minDistSq = dSq;
      }
    }
    return Math.sqrt(minDistSq);
  }

  private static AirspaceZoneResponse toResponse(BqpZone zone, Long distanceMeters) {
    PolygonRings primaryPoly = zone.polygons()[0];
    List<GeoPoint> outerPoints =
        toGeoPoints(primaryPoly.outerLatsE5(), primaryPoly.outerLonsE5(), MAX_DTO_RING_VERTICES);
    String prefix = zone.layerId() == 1 ? "Vùng Cấm Bay BQP #" : "Vùng Hạn Chế Bay BQP #";
    String description =
        zone.layerId() == 1
            ? "Khu vực cấm bay công bố trên cổng thông tin Bộ Quốc phòng (mã BQP #"
                + zone.id()
                + ")."
            : "Khu vực hạn chế bay công bố trên cổng thông tin Bộ Quốc phòng (mã BQP #"
                + zone.id()
                + ").";
    String zoneType = zone.layerId() == 1 ? "NO_FLY_ZONE" : "RESTRICTED_ZONE";
    return new AirspaceZoneResponse(
        zone.code(),
        prefix + zone.id(),
        "Việt Nam (cambay.mod.gov.vn)",
        zoneType,
        BigDecimal.valueOf(zone.repLat()).setScale(5, RoundingMode.HALF_UP),
        BigDecimal.valueOf(zone.repLon()).setScale(5, RoundingMode.HALF_UP),
        zone.approxRadiusMeters(),
        zone.layerId() == 1 ? 0 : 120,
        "Cục Tác chiến - Bộ Tổng Tham mưu (Bộ Quốc phòng)",
        "Nghị định 288/2025/NĐ-CP & cambay.mod.gov.vn",
        description,
        distanceMeters,
        "POLYGON",
        outerPoints);
  }

  private static List<GeoPoint> toGeoPoints(int[] latsE5, int[] lonsE5, int maxVertices) {
    int n = latsE5.length;
    if (n <= maxVertices) {
      List<GeoPoint> pts = new ArrayList<>(n);
      for (int i = 0; i < n; i++) {
        pts.add(new GeoPoint(latsE5[i] / COORD_SCALE, lonsE5[i] / COORD_SCALE));
      }
      return List.copyOf(pts);
    }
    List<GeoPoint> pts = new ArrayList<>(maxVertices);
    for (int k = 0; k < maxVertices; k++) {
      int idx = (int) ((long) k * n / maxVertices);
      pts.add(new GeoPoint(latsE5[idx] / COORD_SCALE, lonsE5[idx] / COORD_SCALE));
    }
    return List.copyOf(pts);
  }

  private static BqpAirspaceIndex loadFromClasspath(String resourcePath) {
    long startNanos = System.nanoTime();
    try (InputStream rawIn = BqpAirspaceIndex.class.getResourceAsStream(resourcePath)) {
      if (rawIn == null) {
        log.warn(
            "BQP spatial index resource {} not found on classpath; running without it.",
            resourcePath);
        return new BqpAirspaceIndex(List.of(), Map.of());
      }
      try (DataInputStream in =
          new DataInputStream(new BufferedInputStream(new GZIPInputStream(rawIn, 65536), 65536))) {
        int magic = in.readInt();
        int version = in.readInt();
        int count = in.readInt();
        if (magic != MAGIC_CBZ1 || version != FORMAT_VERSION || count < 0) {
          throw new IOException(
              "Invalid BQP binary header: magic="
                  + Integer.toHexString(magic)
                  + " version="
                  + version);
        }

        List<BqpZone> loaded = new ArrayList<>(count);
        Map<Long, List<BqpZone>> tempGrid = new HashMap<>(count * 2);
        for (int z = 0; z < count; z++) {
          int id = in.readInt();
          byte layerId = in.readByte();
          int minLatE5 = in.readInt();
          int maxLatE5 = in.readInt();
          int minLonE5 = in.readInt();
          int maxLonE5 = in.readInt();
          int repLatE5 = in.readInt();
          int repLonE5 = in.readInt();
          int polyCount = in.readUnsignedShort();
          PolygonRings[] polys = new PolygonRings[polyCount];
          for (int p = 0; p < polyCount; p++) {
            int ringCount = in.readUnsignedShort();
            int outerVerts = in.readInt();
            int[] outerLats = new int[outerVerts];
            int[] outerLons = new int[outerVerts];
            for (int v = 0; v < outerVerts; v++) {
              outerLats[v] = in.readInt();
              outerLons[v] = in.readInt();
            }
            int holeCount = Math.max(0, ringCount - 1);
            int[][] holeLats = new int[holeCount][];
            int[][] holeLons = new int[holeCount][];
            for (int h = 0; h < holeCount; h++) {
              int hv = in.readInt();
              int[] hl = new int[hv];
              int[] hn = new int[hv];
              for (int v = 0; v < hv; v++) {
                hl[v] = in.readInt();
                hn[v] = in.readInt();
              }
              holeLats[h] = hl;
              holeLons[h] = hn;
            }
            polys[p] = new PolygonRings(outerLats, outerLons, holeLats, holeLons);
          }

          BqpZone zone =
              new BqpZone(
                  id, layerId, minLatE5, maxLatE5, minLonE5, maxLonE5, repLatE5, repLonE5, polys);
          loaded.add(zone);

          int cMinLat = (int) Math.floor((minLatE5 / COORD_SCALE) / GRID_STEP_DEG);
          int cMaxLat = (int) Math.floor((maxLatE5 / COORD_SCALE) / GRID_STEP_DEG);
          int cMinLon = (int) Math.floor((minLonE5 / COORD_SCALE) / GRID_STEP_DEG);
          int cMaxLon = (int) Math.floor((maxLonE5 / COORD_SCALE) / GRID_STEP_DEG);
          for (int cy = cMinLat; cy <= cMaxLat; cy++) {
            for (int cx = cMinLon; cx <= cMaxLon; cx++) {
              tempGrid.computeIfAbsent(cellKey(cy, cx), ignored -> new ArrayList<>()).add(zone);
            }
          }
        }

        Map<Long, BqpZone[]> compactGrid = new HashMap<>(tempGrid.size() * 4 / 3 + 1);
        for (Map.Entry<Long, List<BqpZone>> entry : tempGrid.entrySet()) {
          compactGrid.put(entry.getKey(), entry.getValue().toArray(BqpZone[]::new));
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        log.info(
            "Loaded {} BQP cambay.mod.gov.vn z11 airspace zones across {} grid cells in {} ms",
            loaded.size(),
            compactGrid.size(),
            elapsedMs);
        return new BqpAirspaceIndex(List.copyOf(loaded), compactGrid);
      }
    } catch (Exception ex) {
      log.error("Failed to load BQP airspace index from {}: {}", resourcePath, ex.getMessage(), ex);
      return new BqpAirspaceIndex(List.of(), Map.of());
    }
  }

  private static long cellKey(int cellLat, int cellLon) {
    return (((long) cellLat) << 32) | (cellLon & 0xFFFF_FFFFL);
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
    return 6_371_000.0 * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
  }
}
