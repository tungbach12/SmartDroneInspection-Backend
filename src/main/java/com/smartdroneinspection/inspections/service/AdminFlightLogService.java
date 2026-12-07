package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.inspections.api.dto.response.AdminFlightLogPageResponse;
import com.smartdroneinspection.inspections.api.dto.response.AdminFlightLogResponse;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only centralized flight sortie log query for Administrators. */
@Service
public class AdminFlightLogService {

  private final JdbcTemplate jdbcTemplate;

  public AdminFlightLogService(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Transactional(readOnly = true)
  public AdminFlightLogPageResponse list(
      int page,
      int size,
      UUID inspectorId,
      UUID inspectionId,
      String status,
      String telemetrySource,
      LocalDate from,
      LocalDate to,
      String query) {
    int safePage = Math.max(page, 0);
    int safeSize = Math.min(Math.max(size, 1), 100);

    StringBuilder where = new StringBuilder(" where 1 = 1");
    List<Object> params = new ArrayList<>();

    if (inspectorId != null) {
      where.append(" and i.inspector_id = ?");
      params.add(inspectorId);
    }
    if (inspectionId != null) {
      where.append(" and f.inspection_id = ?");
      params.add(inspectionId);
    }
    String cleanStatus = normalize(status);
    if (!cleanStatus.isEmpty()) {
      where.append(" and upper(coalesce(f.flight_final_state, fs.status, '')) = ?");
      params.add(cleanStatus.toUpperCase(Locale.ROOT));
    }
    String cleanSource = normalize(telemetrySource);
    if (!cleanSource.isEmpty()) {
      where.append(" and upper(coalesce(f.telemetry_source, '')) = ?");
      params.add(cleanSource.toUpperCase(Locale.ROOT));
    }
    if (from != null) {
      where.append(" and f.flight_date >= ?");
      params.add(Date.valueOf(from));
    }
    if (to != null) {
      where.append(" and f.flight_date <= ?");
      params.add(Date.valueOf(to));
    }
    String cleanQuery = normalize(query);
    if (!cleanQuery.isEmpty()) {
      String pattern = "%" + cleanQuery.toLowerCase(Locale.ROOT) + "%";
      where.append(
          """
           and (
             lower(coalesce(u.full_name, '')) like ?
             or lower(coalesce(u.email, '')) like ?
             or lower(coalesce(d.serial_number, '')) like ?
             or lower(coalesce(d.model, '')) like ?
             or lower(coalesce(a.name, '')) like ?
             or lower(coalesce(f.flight_label, '')) like ?
             or lower(cast(f.inspection_id as text)) like ?
           )
          """);
      for (int i = 0; i < 7; i++) {
        params.add(pattern);
      }
    }

    String fromClause =
        """
         from field_session_flights f
         join field_sessions fs on fs.id = f.field_session_id
         join inspections i on i.id = f.inspection_id
         left join users u on u.id = i.inspector_id
         left join drones d on d.id = i.drone_id
         left join assets a on a.id = i.asset_id
        """;

    long total =
        Optional.ofNullable(
                jdbcTemplate.queryForObject(
                    "select count(*)" + fromClause + where, Long.class, params.toArray()))
            .orElse(0L);

    List<Object> pageParams = new ArrayList<>(params);
    pageParams.add(safeSize);
    pageParams.add((long) safePage * safeSize);

    List<AdminFlightLogResponse> items =
        jdbcTemplate.query(
            """
            select f.id as flight_id,
                   f.field_session_id,
                   f.inspection_id,
                   i.inspector_id,
                   u.full_name as inspector_name,
                   u.email as inspector_email,
                   i.drone_id,
                   d.serial_number as drone_serial_number,
                   d.model as drone_model,
                   i.asset_id,
                   a.name as asset_name,
                   f.flight_number,
                   f.flight_date,
                   f.flight_label,
                   f.telemetry_source,
                   f.started_at,
                   f.ended_at,
                   f.flight_duration_seconds,
                   f.distance_flown_meters,
                   f.max_altitude_meters,
                   f.start_battery_percent,
                   f.end_battery_percent,
                   coalesce(f.flight_final_state, fs.status) as flight_final_state,
                   (f.started_at is not null
                    or f.ended_at is not null
                    or f.flight_duration_seconds is not null
                    or f.distance_flown_meters is not null) as has_flight_report,
                   (select count(*) from flight_airspace_violations v
                    where v.field_session_id = f.field_session_id
                      and (v.flight_id is null or v.flight_id = f.id)) as airspace_violations_count,
                   f.created_at
            """
                + fromClause
                + where
                + " order by f.flight_date desc, f.created_at desc limit ? offset ?",
            (rs, rowNum) ->
                new AdminFlightLogResponse(
                    rs.getObject("flight_id", UUID.class),
                    rs.getObject("field_session_id", UUID.class),
                    rs.getObject("inspection_id", UUID.class),
                    rs.getObject("inspector_id", UUID.class),
                    rs.getString("inspector_name"),
                    rs.getString("inspector_email"),
                    rs.getObject("drone_id", UUID.class),
                    rs.getString("drone_serial_number"),
                    rs.getString("drone_model"),
                    rs.getObject("asset_id", UUID.class),
                    rs.getString("asset_name"),
                    rs.getInt("flight_number"),
                    toLocalDate(rs.getDate("flight_date")),
                    rs.getString("flight_label"),
                    rs.getString("telemetry_source"),
                    toInstant(rs.getTimestamp("started_at")),
                    toInstant(rs.getTimestamp("ended_at")),
                    rs.getObject("flight_duration_seconds", Integer.class),
                    rs.getBigDecimal("distance_flown_meters"),
                    rs.getBigDecimal("max_altitude_meters"),
                    rs.getObject("start_battery_percent", Integer.class),
                    rs.getObject("end_battery_percent", Integer.class),
                    rs.getString("flight_final_state"),
                    rs.getBoolean("has_flight_report"),
                    rs.getLong("airspace_violations_count"),
                    toInstant(rs.getTimestamp("created_at"))),
            pageParams.toArray());

    int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);
    return new AdminFlightLogPageResponse(items, safePage, safeSize, total, totalPages);
  }

  private static String normalize(String raw) {
    return raw == null ? "" : raw.trim();
  }

  private static LocalDate toLocalDate(Date value) {
    return value != null ? value.toLocalDate() : null;
  }

  private static Instant toInstant(Timestamp value) {
    return value != null ? value.toInstant() : null;
  }
}
