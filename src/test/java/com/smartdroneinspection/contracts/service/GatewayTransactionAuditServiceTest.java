package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.contracts.api.dto.response.GatewayTransactionAuditResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class GatewayTransactionAuditServiceTest {

  @Test
  @SuppressWarnings("unchecked")
  void returnsPaginatedGatewayVerificationEventsAndSummaryCounts() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(2L);
    when(jdbc.queryForMap(anyString()))
        .thenReturn(
            Map.of(
                "applied_cnt",
                5L,
                "mismatch_cnt",
                1L,
                "not_found_cnt",
                0L,
                "rejected_cnt",
                2L,
                "error_cnt",
                0L));
    UUID reqId = UUID.randomUUID();
    GatewayTransactionAuditResponse tx =
        new GatewayTransactionAuditResponse(
            UUID.randomUUID(),
            "SEPAY",
            "TXN-123",
            100234L,
            3000000L,
            "00112233",
            "APPLIED",
            "Deposit applied",
            Instant.now(),
            Instant.now(),
            "DEPOSIT",
            reqId,
            null);
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
        .thenReturn(List.of(tx));

    GatewayTransactionAuditService service = new GatewayTransactionAuditService(jdbc);
    var res =
        service.list(0, 25, "SEPAY", "APPLIED", 100234L, LocalDate.of(2026, 12, 1), null, "TXN");

    assertThat(res.totalElements()).isEqualTo(2L);
    assertThat(res.appliedCount()).isEqualTo(5L);
    assertThat(res.mismatchCount()).isEqualTo(1L);
    assertThat(res.rejectedCount()).isEqualTo(2L);
    assertThat(res.items()).hasSize(1);
    assertThat(res.items().getFirst().matchedTargetKind()).isEqualTo("DEPOSIT");

    // Verify RowMapper resolution branches (SETTLEMENT / unmatched) + ALL filters
    var unfiltered = service.list(-1, 500, "ALL", "ALL", null, null, null, null);
    assertThat(unfiltered.page()).isZero();
    assertThat(unfiltered.size()).isEqualTo(100);

    org.mockito.ArgumentCaptor<RowMapper<GatewayTransactionAuditResponse>> mapperCaptor =
        org.mockito.ArgumentCaptor.forClass(RowMapper.class);
    org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.times(2))
        .query(anyString(), mapperCaptor.capture(), any(Object[].class));
    var rs = mock(java.sql.ResultSet.class);
    try {
      UUID id = UUID.randomUUID();
      UUID occId = UUID.randomUUID();
      when(rs.getObject("id", UUID.class)).thenReturn(id);
      when(rs.getObject("matched_occ_request_id", UUID.class)).thenReturn(reqId);
      when(rs.getObject("matched_occurrence_id", UUID.class)).thenReturn(occId);
      when(rs.getString("gateway")).thenReturn("VNPAY");
      when(rs.getString("status")).thenReturn("APPLIED");
      when(rs.getTimestamp("received_at")).thenReturn(java.sql.Timestamp.from(Instant.now()));
      var mapped = mapperCaptor.getValue().mapRow(rs, 0);
      assertThat(mapped.matchedTargetKind()).isEqualTo("SETTLEMENT");
      assertThat(mapped.matchedOccurrenceId()).isEqualTo(occId);
      when(rs.getBoolean("matched_payout")).thenReturn(true);
      var payout = mapperCaptor.getValue().mapRow(rs, 0);
      assertThat(payout.matchedTargetKind()).isEqualTo("PAYOUT");
      assertThat(payout.matchedRequestId()).isEqualTo(reqId);
      assertThat(payout.matchedOccurrenceId()).isEqualTo(occId);
    } catch (java.sql.SQLException ex) {
      throw new AssertionError(ex);
    }
  }
}
