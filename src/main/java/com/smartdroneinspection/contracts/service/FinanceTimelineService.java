package com.smartdroneinspection.contracts.service;

import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.*;

import com.smartdroneinspection.contracts.domain.*;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class FinanceTimelineService {
  private final JdbcTemplate jdbc;
  private final ServiceRequestOccurrenceRepository occurrences;
  private final ServiceRequestRepository requests;
  private final UserAccess users;

  public FinanceTimelineService(
      JdbcTemplate jdbc,
      ServiceRequestOccurrenceRepository occurrences,
      ServiceRequestRepository requests,
      UserAccess users) {
    this.jdbc = jdbc;
    this.occurrences = occurrences;
    this.requests = requests;
    this.users = users;
  }

  public record Entry(
      Instant at,
      String kind,
      BigDecimal amount,
      String reference,
      String actorName,
      String note,
      String requestReference,
      UUID refundId) {}

  private Entry event(
      Instant at, String kind, BigDecimal amount, String reference, UUID actor, String note) {
    return event(at, kind, amount, reference, actor, note, null);
  }

  private Entry event(
      Instant at,
      String kind,
      BigDecimal amount,
      String reference,
      UUID actor,
      String note,
      String requestReference) {
    String name =
        actor == null || at == null
            ? null
            : users.findActiveUser(actor).map(UserAccess.ActiveUser::fullName).orElse(null);
    return new Entry(at, kind, amount, reference, name, note, requestReference, null);
  }

  public record Proof(
      UUID id,
      String kind,
      String reference,
      String bank,
      String maskedAccount,
      String holder,
      Instant transferredAt) {}

  public record FileData(String type, byte[] bytes) {}

  public record Timeline(
      String status, Instant dueAt, Integer lateDays, List<Entry> entries, List<Proof> proofs) {}

  private record Scope(
      ServiceRequest request,
      ServiceRequestOccurrence occurrence,
      boolean internal,
      boolean inspector) {}

  private static BusinessException denied() {
    return new BusinessException(
        HttpStatus.NOT_FOUND, "FINANCE_NOT_FOUND", "Financial record not found");
  }

  private Scope scope(UUID userId, UUID occurrenceId) {
    var user = users.findActiveUser(userId).orElseThrow(FinanceTimelineService::denied);
    var o = occurrences.findById(occurrenceId).orElseThrow(FinanceTimelineService::denied);
    var r = requests.findById(o.getRequestId()).orElseThrow(FinanceTimelineService::denied);
    boolean internal =
        user.hasRole(Roles.ADMIN)
            || (user.hasRole(Roles.MANAGER) && userId.equals(r.getAssignedManagerId()));
    boolean inspector =
        !internal && user.hasRole(Roles.INSPECTOR) && userId.equals(o.getInspectorId());
    if (!internal
        && !inspector
        && !(user.hasRole(Roles.CUSTOMER) && userId.equals(r.getOwnerCustomerId()))) throw denied();
    return new Scope(r, o, internal, inspector);
  }

  public byte[] refundReceipt(UUID userId, UUID id, UUID refundId) {
    var access = scope(userId, id);
    if (access.inspector()) throw denied();
    var o = access.occurrence();
    var refund =
        o.getRefunds().stream()
            .filter(
                f ->
                    refundId.equals(f.getId())
                        && f.getCompletedAt() != null
                        && f.getStatus() == ServiceRefund.RefundStatus.COMPLETED)
            .findFirst()
            .orElseThrow(FinanceTimelineService::denied);
    var body =
        new StringBuilder(
            """
        <html><head><meta charset="utf-8"/><style>
        body{font-family:'Receipt Sans',sans-serif;color:#192738;font-size:11pt}
        table{width:100%;border-collapse:collapse}td{padding:3mm;border-bottom:1px solid #dedede}
        .label{width:36%;color:#525f70}.value{font-weight:bold;word-wrap:break-word}
        </style></head><body><h1>SmartDroneInspection</h1><h2>Refund receipt / Biên lai hoàn tiền</h2><table>
        """);
    row(body, "Số tiền đã hoàn", money(refund.getAmount()));
    row(body, "Ngày hoàn", formatIct(refund.getCompletedAt()));
    row(body, "Mã chuyển khoản", refund.getReference());
    row(body, "Mã yêu cầu hoàn", refund.getRequestReference());
    row(body, "Hồ sơ", access.request().getDescription());
    row(body, "Kỳ kiểm định", "#" + o.getOccurrenceIndex());
    timeline(userId, id).proofs().stream()
        .filter(
            p ->
                "REFUND".equals(p.kind())
                    && p.reference() != null
                    && p.reference().equals(refund.getReference()))
        .findFirst()
        .ifPresent(
            p ->
                row(body, "Người nhận", p.holder() + " · " + p.bank() + " · " + p.maskedAccount()));
    if (o.isDepositPaid()) {
      row(body, "Cọc phân bổ", money(o.getDepositAmount()));
      row(body, "Mã cọc", access.request().getDepositReference());
    }
    row(body, "Thanh toán còn lại", money(o.getCapturedSettlement()));
    row(body, "Mã thanh toán", o.getPaymentReference());
    body.append(
        "</table><p>Biên lai do hệ thống lập theo xác nhận của quản lý. Chứng từ ngân hàng được lưu riêng.</p></body></html>");
    try {
      return renderPdf(body.toString());
    } catch (java.io.IOException ex) {
      throw new BusinessException(
          HttpStatus.SERVICE_UNAVAILABLE, "REFUND_PDF_UNAVAILABLE", "Unable to generate receipt");
    }
  }

  public Timeline timeline(UUID userId, UUID id) {
    var access = scope(userId, id);
    var o = access.occurrence();
    var r = access.request();
    boolean internal = access.internal();
    var items = new ArrayList<Entry>();
    Instant deadline = o.getPaymentDueAt();
    Instant settled = o.getPaymentConfirmedAt();
    Integer late = null;
    if (!access.inspector()) {
      if (deadline != null)
        late =
            (int)
                Math.max(
                    0,
                    ChronoUnit.DAYS.between(
                        deadline.atZone(PaymentDueExpiryService.VN).toLocalDate(),
                        (settled == null ? DemoClock.now() : settled)
                            .atZone(PaymentDueExpiryService.VN)
                            .toLocalDate()));
      if (o.isDepositPaid())
        items.add(
            event(
                r.getDepositConfirmedAt(),
                "DEPOSIT_ALLOCATED",
                o.getDepositAmount(),
                r.getDepositReference(),
                null,
                r.getDepositMethod()));
      items.add(
          event(
              o.getReportAcceptedAt(),
              "PAYMENT_DUE",
              o.getRemainingBalanceDue(),
              null,
              null,
              null));
      if (settled != null)
        items.add(
            event(
                settled,
                "PAYMENT_SETTLED",
                o.getCapturedSettlement(),
                o.getPaymentReference(),
                internal ? o.getPaymentConfirmedByUserId() : null,
                o.getPaymentMethod()));
      for (var f : o.getRefunds()) {
        items.add(
            event(
                f.getInitiatedAt(),
                "REFUND_REQUESTED",
                f.getAmount(),
                f.getRequestReference(),
                internal ? f.getInitiatedByUserId() : null,
                internal || userId.equals(f.getInitiatedByUserId()) ? f.getReason() : null));
        items.add(
            event(
                f.getApprovedAt(),
                "REFUND_APPROVED",
                f.getAmount(),
                f.getRequestReference(),
                internal ? f.getApprovedBy() : null,
                null));
        items.add(
            event(
                f.getCancelledAt(),
                "REFUND_REJECTED",
                f.getAmount(),
                f.getRequestReference(),
                internal ? f.getCancelledByUserId() : null,
                f.getCancellationReason()));
        if (f.getStatus() == ServiceRefund.RefundStatus.COMPLETED && f.getCompletedAt() != null) {
          var paid =
              event(
                  f.getCompletedAt(),
                  "REFUNDED",
                  f.getAmount(),
                  f.getReference(),
                  internal ? f.getCompletedByUserId() : null,
                  null,
                  f.getRequestReference());
          items.add(
              new Entry(
                  paid.at(),
                  paid.kind(),
                  paid.amount(),
                  paid.reference(),
                  paid.actorName(),
                  null,
                  paid.requestReference(),
                  f.getId()));
        }
      }
    }
    if (internal || access.inspector()) {
      var payout = o.getPayout();
      if (payout != null) {
        var bank = payout.getRecipientNumber();
        var note =
            bank == null
                ? null
                : payout.getRecipientBank()
                    + " · ****"
                    + bank.substring(Math.max(0, bank.length() - 4))
                    + " · "
                    + payout.getRecipientHolder();
        items.add(
            event(
                o.getPayoutRecordedAt(),
                o.getPayoutAdvanceAmount().signum() > 0 ? "ADVANCED" : "PAYOUT_PAID",
                o.getFinalPayoutAmount(),
                o.getPayoutReference(),
                internal ? o.getPayoutRecordedByUserId() : null,
                note));
        if (internal) {
          items.add(
              event(
                  o.getPayment().getAdvanceRecoveredAt(),
                  "ADVANCE_RECOVERED",
                  o.getPayoutAdvanceRecoveredAmount(),
                  o.getPaymentReference(),
                  null,
                  null));
          for (var f : o.getRefunds())
            if (f.getCompletedAt() != null
                && f.getPlatformAbsorbedAmount() != null
                && f.getPlatformAbsorbedAmount().signum() > 0)
              items.add(
                  event(
                      f.getCompletedAt(),
                      "PLATFORM_COST",
                      f.getPlatformAbsorbedAmount(),
                      f.getReference(),
                      null,
                      null));
        }
      }
    }
    jdbc.query(
        "SELECT * FROM finance_events WHERE occurrence_id=? ORDER BY id",
        rs -> {
          String kind = rs.getString("kind");
          if (internal
              || (access.inspector()
                  ? Set.of("HOLD_RELEASED", "PAYOUT_HELD").contains(kind)
                  : Set.of("ORDER_OPENED", "ORDER_CANCELLED").contains(kind)))
            items.add(
                event(
                    rs.getTimestamp("at_time").toInstant(),
                    kind,
                    rs.getBigDecimal("amount"),
                    rs.getString("reference"),
                    internal ? rs.getObject("actor", UUID.class) : null,
                    rs.getString("note")));
        },
        id);
    items.removeIf(i -> i.at() == null);
    items.sort(Comparator.comparing(Entry::at));
    var proofs =
        jdbc.query(
            """
        SELECT id,kind,reference,bank,right(account_number,4) AS suffix,holder,transferred_at FROM finance_transfer_proofs
        WHERE occurrence_id=? AND (? OR kind=?) ORDER BY recorded_at
        """,
            (rs, i) ->
                new Proof(
                    rs.getObject("id", UUID.class),
                    rs.getString("kind"),
                    rs.getString("reference"),
                    rs.getString("bank"),
                    "****" + rs.getString("suffix"),
                    rs.getString("holder"),
                    rs.getTimestamp("transferred_at").toInstant()),
            id,
            internal,
            access.inspector() ? "PAYOUT" : "REFUND");
    String state =
        access.inspector()
            ? (o.getPayoutStatus() == null ? null : o.getPayoutStatus().name())
            : o.getSettlementStatus();
    return new Timeline(state, access.inspector() ? null : deadline, late, items, proofs);
  }

  public FileData download(UUID userId, UUID occurrenceId, UUID proofId) {
    var access = scope(userId, occurrenceId);
    return jdbc
        .query(
            "SELECT media_type,content FROM finance_transfer_proofs WHERE id=? AND occurrence_id=? AND (? OR kind=?)",
            (rs, i) -> new FileData(rs.getString(1), rs.getBytes(2)),
            proofId,
            occurrenceId,
            access.internal(),
            access.inspector() ? "PAYOUT" : "REFUND")
        .stream()
        .findFirst()
        .orElseThrow(FinanceTimelineService::denied);
  }
}
