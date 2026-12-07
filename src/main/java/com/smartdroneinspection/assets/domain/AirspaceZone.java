package com.smartdroneinspection.assets.domain;

import com.smartdroneinspection.shared.api.GeoPoint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "airspace_zones")
public class AirspaceZone {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "code", nullable = false, unique = true, length = 64)
  private String code;

  @Column(name = "name", nullable = false, length = 255)
  private String name;

  @Column(name = "region", nullable = false, length = 128)
  private String region;

  @Column(name = "zone_type", nullable = false, length = 24)
  private String zoneType;

  @Column(name = "geometry_type", nullable = false, length = 16)
  private String geometryType;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "polygon_coordinates", nullable = false, columnDefinition = "jsonb")
  private List<GeoPoint> polygonCoordinates = new ArrayList<>();

  @Column(name = "center_latitude", nullable = false, precision = 9, scale = 6)
  private BigDecimal centerLatitude;

  @Column(name = "center_longitude", nullable = false, precision = 9, scale = 6)
  private BigDecimal centerLongitude;

  @Column(name = "radius_meters", nullable = false)
  private int radiusMeters;

  @Column(name = "max_altitude_meters_agl", nullable = false)
  private int maxAltitudeMetersAgl;

  @Column(name = "authority", nullable = false, length = 255)
  private String authority;

  @Column(name = "legal_basis", nullable = false, length = 500)
  private String legalBasis;

  @Column(name = "description", length = 2000)
  private String description;

  @Column(name = "is_active", nullable = false)
  private boolean active;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected AirspaceZone() {}

  public AirspaceZone(
      UUID id,
      String code,
      String name,
      String region,
      String zoneType,
      String geometryType,
      List<GeoPoint> polygonCoordinates,
      BigDecimal centerLatitude,
      BigDecimal centerLongitude,
      int radiusMeters,
      int maxAltitudeMetersAgl,
      String authority,
      String legalBasis,
      String description,
      boolean active) {
    this.id = id != null ? id : UUID.randomUUID();
    this.code = code;
    this.name = name;
    this.region = region;
    this.zoneType = zoneType;
    this.geometryType = geometryType != null ? geometryType : "POLYGON";
    this.polygonCoordinates =
        polygonCoordinates != null ? new ArrayList<>(polygonCoordinates) : new ArrayList<>();
    this.centerLatitude = centerLatitude;
    this.centerLongitude = centerLongitude;
    this.radiusMeters = radiusMeters;
    this.maxAltitudeMetersAgl = maxAltitudeMetersAgl;
    this.authority = authority;
    this.legalBasis = legalBasis;
    this.description = description;
    this.active = active;
    this.createdAt = Instant.now();
    this.updatedAt = this.createdAt;
  }

  public UUID getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public String getName() {
    return name;
  }

  public String getRegion() {
    return region;
  }

  public String getZoneType() {
    return zoneType;
  }

  public String getGeometryType() {
    return geometryType;
  }

  public List<GeoPoint> getPolygonCoordinates() {
    return polygonCoordinates != null ? List.copyOf(polygonCoordinates) : List.of();
  }

  public BigDecimal getCenterLatitude() {
    return centerLatitude;
  }

  public BigDecimal getCenterLongitude() {
    return centerLongitude;
  }

  public int getRadiusMeters() {
    return radiusMeters;
  }

  public int getMaxAltitudeMetersAgl() {
    return maxAltitudeMetersAgl;
  }

  public String getAuthority() {
    return authority;
  }

  public String getLegalBasis() {
    return legalBasis;
  }

  public String getDescription() {
    return description;
  }

  public boolean isActive() {
    return active;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
