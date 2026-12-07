package com.smartdroneinspection.shared.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java planar tangent-plane & geodesic polygon math utilities for airspace zones and asset
 * boundary polygons without external native GIS dependencies.
 */
public final class PolygonGeometry {

  public static final double EARTH_RADIUS_METERS = 6_371_000.0;
  private static final double EPSILON = 1e-9;

  public record CentroidAndArea(
      BigDecimal latitude, BigDecimal longitude, BigDecimal areaSquareMeters) {}

  private record PlanarPoint(double x, double y) {}

  private PolygonGeometry() {}

  public static List<GeoPoint> regularPolygonFromCircle(
      double centerLat, double centerLon, double radiusMeters, int sides) {
    int n = Math.max(3, sides);
    if (radiusMeters <= 0) {
      return List.of();
    }
    double latRad = Math.toRadians(centerLat);
    double cosLat = Math.max(1e-6, Math.cos(latRad));
    List<GeoPoint> points = new ArrayList<>(n);
    for (int i = 0; i < n; i++) {
      double angle = Math.toRadians(i * (360.0 / n));
      double dLat = Math.toDegrees((radiusMeters / EARTH_RADIUS_METERS) * Math.cos(angle));
      double dLon =
          Math.toDegrees((radiusMeters / (EARTH_RADIUS_METERS * cosLat)) * Math.sin(angle));
      points.add(new GeoPoint(round6(centerLat + dLat), round6(centerLon + dLon)));
    }
    return List.copyOf(points);
  }

  public static boolean containsPoint(List<GeoPoint> polygon, double lat, double lon) {
    if (polygon == null || polygon.size() < 3) {
      return false;
    }
    List<GeoPoint> ring = openRing(polygon);
    if (ring.size() < 3) {
      return false;
    }
    GeoPoint origin = referenceOrigin(ring, lat, lon);
    List<PlanarPoint> pts = toPlanar(ring, origin);
    PlanarPoint p = project(lat, lon, origin);

    boolean inside = false;
    for (int i = 0, j = pts.size() - 1; i < pts.size(); j = i++) {
      PlanarPoint a = pts.get(j);
      PlanarPoint b = pts.get(i);
      if (pointToSegmentDistance(p, a, b) <= 0.1) {
        return true;
      }
      boolean intersect =
          ((b.y() > p.y()) != (a.y() > p.y()))
              && (p.x() < (a.x() - b.x()) * (p.y() - b.y()) / ((a.y() - b.y()) + 0.0) + b.x());
      if (intersect) {
        inside = !inside;
      }
    }
    return inside;
  }

  public static boolean polygonsIntersect(List<GeoPoint> polyA, List<GeoPoint> polyB) {
    if (polyA == null || polyB == null || polyA.size() < 3 || polyB.size() < 3) {
      return false;
    }
    List<GeoPoint> ringA = openRing(polyA);
    List<GeoPoint> ringB = openRing(polyB);
    if (ringA.size() < 3 || ringB.size() < 3) {
      return false;
    }
    for (GeoPoint vertex : ringA) {
      if (containsPoint(ringB, vertex.latitude(), vertex.longitude())) {
        return true;
      }
    }
    for (GeoPoint vertex : ringB) {
      if (containsPoint(ringA, vertex.latitude(), vertex.longitude())) {
        return true;
      }
    }
    GeoPoint origin = ringA.getFirst();
    List<PlanarPoint> planarA = toPlanar(ringA, origin);
    List<PlanarPoint> planarB = toPlanar(ringB, origin);
    for (int i = 0; i < planarA.size(); i++) {
      PlanarPoint a1 = planarA.get(i);
      PlanarPoint a2 = planarA.get((i + 1) % planarA.size());
      for (int j = 0; j < planarB.size(); j++) {
        PlanarPoint b1 = planarB.get(j);
        PlanarPoint b2 = planarB.get((j + 1) % planarB.size());
        if (segmentsIntersect(a1, a2, b1, b2)) {
          return true;
        }
      }
    }
    return false;
  }

  public static double distanceMetersToBoundary(List<GeoPoint> polygon, double lat, double lon) {
    if (polygon == null || polygon.size() < 3) {
      return Double.POSITIVE_INFINITY;
    }
    if (containsPoint(polygon, lat, lon)) {
      return 0.0;
    }
    List<GeoPoint> ring = openRing(polygon);
    GeoPoint origin = new GeoPoint(lat, lon);
    List<PlanarPoint> pts = toPlanar(ring, origin);
    PlanarPoint p = new PlanarPoint(0.0, 0.0);

    double minMeters = Double.POSITIVE_INFINITY;
    for (int i = 0, j = pts.size() - 1; i < pts.size(); j = i++) {
      double dist = pointToSegmentDistance(p, pts.get(j), pts.get(i));
      if (dist < minMeters) {
        minMeters = dist;
      }
    }
    return Math.round(minMeters * 100.0) / 100.0;
  }

  public static double minimumDistanceBetweenPolygons(List<GeoPoint> polyA, List<GeoPoint> polyB) {
    if (polygonsIntersect(polyA, polyB)) {
      return 0.0;
    }
    List<GeoPoint> ringA = openRing(polyA);
    List<GeoPoint> ringB = openRing(polyB);
    double minDist = Double.POSITIVE_INFINITY;
    for (GeoPoint ptA : ringA) {
      minDist = Math.min(minDist, distanceMetersToBoundary(ringB, ptA.latitude(), ptA.longitude()));
    }
    for (GeoPoint ptB : ringB) {
      minDist = Math.min(minDist, distanceMetersToBoundary(ringA, ptB.latitude(), ptB.longitude()));
    }
    return Double.isFinite(minDist)
        ? Math.round(minDist * 100.0) / 100.0
        : Double.POSITIVE_INFINITY;
  }

  public static CentroidAndArea computeCentroidAndArea(List<GeoPoint> polygon) {
    if (polygon == null || polygon.size() < 3) {
      throw new IllegalArgumentException("At least 3 vertices are required for a polygon");
    }
    List<GeoPoint> ring = openRing(polygon);
    if (ring.size() < 3) {
      throw new IllegalArgumentException("At least 3 distinct vertices are required for a polygon");
    }
    GeoPoint origin = arithmeticMean(ring);
    List<PlanarPoint> pts = toPlanar(ring, origin);
    double signedArea2 = 0.0;
    double cxSum = 0.0;
    double cySum = 0.0;
    for (int i = 0, n = pts.size(); i < n; i++) {
      PlanarPoint p0 = pts.get(i);
      PlanarPoint p1 = pts.get((i + 1) % n);
      double cross = (p0.x() * p1.y()) - (p1.x() * p0.y());
      signedArea2 += cross;
      cxSum += (p0.x() + p1.x()) * cross;
      cySum += (p0.y() + p1.y()) * cross;
    }
    double area = Math.abs(signedArea2) * 0.5;
    double centroidX;
    double centroidY;
    if (Math.abs(signedArea2) > EPSILON) {
      centroidX = cxSum / (3.0 * signedArea2);
      centroidY = cySum / (3.0 * signedArea2);
    } else {
      centroidX = pts.stream().mapToDouble(PlanarPoint::x).average().orElse(0.0);
      centroidY = pts.stream().mapToDouble(PlanarPoint::y).average().orElse(0.0);
    }
    GeoPoint centroid = unproject(centroidX, centroidY, origin);
    return new CentroidAndArea(
        BigDecimal.valueOf(centroid.latitude()).setScale(6, RoundingMode.HALF_UP),
        BigDecimal.valueOf(centroid.longitude()).setScale(6, RoundingMode.HALF_UP),
        BigDecimal.valueOf(area).setScale(2, RoundingMode.HALF_UP));
  }

  public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double lat1Rad = Math.toRadians(lat1);
    double lat2Rad = Math.toRadians(lat2);
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(lat1Rad) * Math.cos(lat2Rad) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    return EARTH_RADIUS_METERS * c;
  }

  private static List<GeoPoint> openRing(List<GeoPoint> polygon) {
    if (polygon.size() >= 2) {
      GeoPoint first = polygon.getFirst();
      GeoPoint last = polygon.getLast();
      if (Math.abs(first.latitude() - last.latitude()) < 1e-7
          && Math.abs(first.longitude() - last.longitude()) < 1e-7) {
        return polygon.subList(0, polygon.size() - 1);
      }
    }
    return polygon;
  }

  private static GeoPoint referenceOrigin(List<GeoPoint> ring, double lat, double lon) {
    double avgLat = ring.isEmpty() ? lat : (ring.getFirst().latitude() + lat) * 0.5;
    double avgLon = ring.isEmpty() ? lon : (ring.getFirst().longitude() + lon) * 0.5;
    return new GeoPoint(avgLat, avgLon);
  }

  private static GeoPoint arithmeticMean(List<GeoPoint> ring) {
    double sumLat = 0.0;
    double sumLon = 0.0;
    for (GeoPoint pt : ring) {
      sumLat += pt.latitude();
      sumLon += pt.longitude();
    }
    return new GeoPoint(sumLat / ring.size(), sumLon / ring.size());
  }

  private static List<PlanarPoint> toPlanar(List<GeoPoint> ring, GeoPoint origin) {
    List<PlanarPoint> result = new ArrayList<>(ring.size());
    for (GeoPoint pt : ring) {
      result.add(project(pt.latitude(), pt.longitude(), origin));
    }
    return result;
  }

  private static PlanarPoint project(double lat, double lon, GeoPoint origin) {
    double cosOrigin = Math.max(1e-6, Math.cos(Math.toRadians(origin.latitude())));
    double x = Math.toRadians(lon - origin.longitude()) * EARTH_RADIUS_METERS * cosOrigin;
    double y = Math.toRadians(lat - origin.latitude()) * EARTH_RADIUS_METERS;
    return new PlanarPoint(x, y);
  }

  private static GeoPoint unproject(double x, double y, GeoPoint origin) {
    double cosOrigin = Math.max(1e-6, Math.cos(Math.toRadians(origin.latitude())));
    double lat = origin.latitude() + Math.toDegrees(y / EARTH_RADIUS_METERS);
    double lon = origin.longitude() + Math.toDegrees(x / (EARTH_RADIUS_METERS * cosOrigin));
    return new GeoPoint(round6(lat), round6(lon));
  }

  private static double pointToSegmentDistance(PlanarPoint p, PlanarPoint a, PlanarPoint b) {
    double dx = b.x() - a.x();
    double dy = b.y() - a.y();
    double lenSq = dx * dx + dy * dy;
    if (lenSq <= EPSILON) {
      return Math.hypot(p.x() - a.x(), p.y() - a.y());
    }
    double t = ((p.x() - a.x()) * dx + (p.y() - a.y()) * dy) / lenSq;
    t = Math.max(0.0, Math.min(1.0, t));
    double projX = a.x() + t * dx;
    double projY = a.y() + t * dy;
    return Math.hypot(p.x() - projX, p.y() - projY);
  }

  private static boolean segmentsIntersect(
      PlanarPoint a1, PlanarPoint a2, PlanarPoint b1, PlanarPoint b2) {
    double d1 = cross(b1, b2, a1);
    double d2 = cross(b1, b2, a2);
    double d3 = cross(a1, a2, b1);
    double d4 = cross(a1, a2, b2);
    if (((d1 > EPSILON && d2 < -EPSILON) || (d1 < -EPSILON && d2 > EPSILON))
        && ((d3 > EPSILON && d4 < -EPSILON) || (d3 < -EPSILON && d4 > EPSILON))) {
      return true;
    }
    return (Math.abs(d1) <= EPSILON && onSegment(b1, b2, a1))
        || (Math.abs(d2) <= EPSILON && onSegment(b1, b2, a2))
        || (Math.abs(d3) <= EPSILON && onSegment(a1, a2, b1))
        || (Math.abs(d4) <= EPSILON && onSegment(a1, a2, b2));
  }

  private static double cross(PlanarPoint o, PlanarPoint a, PlanarPoint b) {
    return (a.x() - o.x()) * (b.y() - o.y()) - (a.y() - o.y()) * (b.x() - o.x());
  }

  private static boolean onSegment(PlanarPoint a, PlanarPoint b, PlanarPoint p) {
    return p.x() >= Math.min(a.x(), b.x()) - EPSILON
        && p.x() <= Math.max(a.x(), b.x()) + EPSILON
        && p.y() >= Math.min(a.y(), b.y()) - EPSILON
        && p.y() <= Math.max(a.y(), b.y()) + EPSILON;
  }

  private static double round6(double value) {
    return Math.round(value * 1_000_000.0) / 1_000_000.0;
  }
}
