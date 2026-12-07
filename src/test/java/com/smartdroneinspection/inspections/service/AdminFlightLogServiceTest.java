package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.inspections.api.dto.response.AdminFlightLogResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class AdminFlightLogServiceTest {

  @Test
  @SuppressWarnings("unchecked")
  void queriesCentralizedFlightLogsWithFiltersAndPagination() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1L);
    AdminFlightLogResponse row =
        new AdminFlightLogResponse(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            "Phạm Văn Bay",
            "inspector@test.com",
            UUID.randomUUID(),
            "SN-M350-01",
            "Matrice 350 RTK",
            UUID.randomUUID(),
            "Landmark Tower",
            1,
            LocalDate.of(2026, 12, 6),
            "Flight #1",
            "LIVE_TELEMETRY",
            Instant.now().minusSeconds(600),
            Instant.now(),
            600,
            new BigDecimal("1250.00"),
            new BigDecimal("48.50"),
            95,
            61,
            "FIELD_COMPLETED",
            true,
            1L,
            Instant.now());
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
        .thenReturn(List.of(row));

    AdminFlightLogService service = new AdminFlightLogService(jdbc);
    var result =
        service.list(
            0,
            25,
            row.inspectorId(),
            null,
            "FIELD_COMPLETED",
            "LIVE_TELEMETRY",
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 31),
            "Matrice");

    assertThat(result.totalElements()).isEqualTo(1);
    assertThat(result.totalPages()).isEqualTo(1);
    assertThat(result.items()).hasSize(1);
    assertThat(result.items().getFirst().airspaceViolationsCount()).isEqualTo(1L);

    // Invoke unfiltered call & RowMapper lambda against mock ResultSet
    var empty = service.list(-1, 500, null, null, "ALL", "ALL", null, null, null);
    assertThat(empty.page()).isZero();
    assertThat(empty.size()).isEqualTo(100);

    org.mockito.ArgumentCaptor<RowMapper<AdminFlightLogResponse>> mapperCaptor =
        org.mockito.ArgumentCaptor.forClass(RowMapper.class);
    org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.times(2))
        .query(anyString(), mapperCaptor.capture(), any(Object[].class));
    var rs = mock(java.sql.ResultSet.class);
    try {
      UUID flightId = UUID.randomUUID();
      when(rs.getObject("flight_id", UUID.class)).thenReturn(flightId);
      when(rs.getObject("field_session_id", UUID.class)).thenReturn(UUID.randomUUID());
      when(rs.getObject("inspection_id", UUID.class)).thenReturn(UUID.randomUUID());
      when(rs.getString("inspector_name")).thenReturn("Bay");
      when(rs.getString("flight_label")).thenReturn("Flight #1");
      when(rs.getString("telemetry_source")).thenReturn("IMPORTED_LOG");
      when(rs.getObject("flight_number", Integer.class)).thenReturn(1);
      when(rs.getBoolean("has_flight_report")).thenReturn(true);
      when(rs.getLong("airspace_violations_count")).thenReturn(2L);
      AdminFlightLogResponse mapped = mapperCaptor.getValue().mapRow(rs, 0);
      assertThat(mapped.flightId()).isEqualTo(flightId);
      assertThat(mapped.airspaceViolationsCount()).isEqualTo(2L);
    } catch (java.sql.SQLException ex) {
      throw new AssertionError(ex);
    }
  }
}
