package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.api.dto.response.GatewayTransactionAuditResponse;
import com.smartdroneinspection.contracts.api.dto.response.GatewayTransactionPageResponse;
import com.smartdroneinspection.contracts.domain.GatewayInboundTransaction;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service exposing gateway webhook/IPN audit logs with order reconciliation. */
@Service
public class GatewayTransactionAuditService {

  private final JdbcTemplate jdbcTemplate;

  public GatewayTransactionAuditService(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Transactional(readOnly = true)
  public GatewayTransactionPageResponse list(
      int page,
      int size,
      String gateway,
      String status,
      Long orderCode,
      LocalDate from,
      LocalDate to,
      String search) {
    int safePage = Math.max(page, 0);
    int safeSize = Math.min(Math.max(size, 1), 100);

    StringBuilder where = new StringBuilder(" where 1 = 1");
    List<Object> params = new ArrayList<>();

    String cleanGateway = normalize(gateway);
    if (!cleanGateway.isEmpty()) {
      where.append(" and upper(g.gateway) = ?");
      params.add(cleanGateway.toUpperCase(Locale.ROOT));
    }
    String cleanStatus = normalize(status);
    if (!cleanStatus.isEmpty()) {
      where.append(" and upper(g.status) = ?");
      params.add(cleanStatus.toUpperCase(Locale.ROOT));
    }
    if (orderCode != null) {
      where.append(" and g.order_code = ?");
      params.add(orderCode);
    }
    if (from != null) {
      where.append(" and g.received_at >= ?");
      params.add(Timestamp.from(from.atStartOfDay(ZoneOffset.UTC).toInstant()));
    }
    if (to != null) {
      where.append(" and g.received_at < ?");
      params.add(Timestamp.from(to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()));
    }
    String cleanSearch = normalize(search);
    if (!cleanSearch.isEmpty()) {
      String pattern = "%" + cleanSearch.toLowerCase(Locale.ROOT) + "%";
      where.append(
          """
           and (
             lower(coalesce(g.external_id, '')) like ?
             or lower(coalesce(g.detail, '')) like ?
             or lower(coalesce(g.account_number, '')) like ?
             or cast(g.order_code as text) like ?
           )
          """);
      for (int i = 0; i < 4; i++) {
        params.add(pattern);
      }
    }

    String fromClause =
        """
         from gateway_inbound_transactions g
         left join service_request_deposits dep_req on dep_req.deposit_order_code = g.order_code
         left join service_payments sp on sp.gateway_order_code = g.order_code
         left join inspector_payouts payout
           on g.gateway = 'SEPAY' and payout.payout_order_code = g.order_code
         left join service_request_occurrences occ on occ.id = coalesce(payout.occurrence_id, sp.occurrence_id)
        """;

    long total =
        Optional.ofNullable(
                jdbcTemplate.queryForObject(
                    "select count(*)" + fromClause + where, Long.class, params.toArray()))
            .orElse(0L);

    var counts =
        jdbcTemplate.queryForMap(
            """
            select
              count(*) filter (where status = 'APPLIED') as applied_cnt,
              count(*) filter (where status = 'AMOUNT_MISMATCH') as mismatch_cnt,
              count(*) filter (where status = 'ORDER_NOT_FOUND') as not_found_cnt,
              count(*) filter (where status = 'REJECTED') as rejected_cnt,
              count(*) filter (where status = 'ERROR') as error_cnt
            from gateway_inbound_transactions
            """);

    List<Object> pageParams = new ArrayList<>(params);
    pageParams.add(safeSize);
    pageParams.add((long) safePage * safeSize);

    List<GatewayTransactionAuditResponse> items =
        jdbcTemplate.query(
            """
            select g.id, g.gateway, g.external_id, g.order_code, g.amount, g.account_number,
                   g.status, g.detail, g.received_at, g.updated_at,
                   dep_req.request_id as matched_dep_request_id,
                   payout.occurrence_id is not null as matched_payout,
                   occ.request_id as matched_occ_request_id,
                   occ.id as matched_occurrence_id
            """
                + fromClause
                + where
                + " order by g.received_at desc, g.id desc limit ? offset ?",
            (rs, rowNum) -> {
              UUID depReqId = rs.getObject("matched_dep_request_id", UUID.class);
              UUID occReqId = rs.getObject("matched_occ_request_id", UUID.class);
              UUID occId = rs.getObject("matched_occurrence_id", UUID.class);
              boolean payoutMatched = rs.getBoolean("matched_payout");
              String targetKind =
                  payoutMatched
                      ? "PAYOUT"
                      : depReqId != null ? "DEPOSIT" : occId != null ? "SETTLEMENT" : null;
              UUID requestId = payoutMatched || depReqId == null ? occReqId : depReqId;
              return new GatewayTransactionAuditResponse(
                  rs.getObject("id", UUID.class),
                  rs.getString("gateway"),
                  rs.getString("external_id"),
                  rs.getObject("order_code", Long.class),
                  rs.getObject("amount", Long.class),
                  rs.getString("account_number"),
                  rs.getString("status"),
                  rs.getString("detail"),
                  toInstant(rs.getTimestamp("received_at")),
                  toInstant(rs.getTimestamp("updated_at")),
                  targetKind,
                  requestId,
                  occId);
            },
            pageParams.toArray());

    int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);
    return new GatewayTransactionPageResponse(
        items,
        safePage,
        safeSize,
        total,
        totalPages,
        asLong(counts.get("applied_cnt")),
        asLong(counts.get("mismatch_cnt")),
        asLong(counts.get("not_found_cnt")),
        asLong(counts.get("rejected_cnt")),
        asLong(counts.get("error_cnt")));
  }

  private static String normalize(String raw) {
    return raw == null ? "" : raw.trim();
  }

  private static long asLong(Object val) {
    return val instanceof Number n ? n.longValue() : 0L;
  }

  private static Instant toInstant(Timestamp ts) {
    return ts != null ? ts.toInstant() : null;
  }

  public static GatewayInboundTransaction.Status parseStatus(String raw) {
    if (raw == null || raw.isBlank()) return null;
    return GatewayInboundTransaction.Status.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }
}
