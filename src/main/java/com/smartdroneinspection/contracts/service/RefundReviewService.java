package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.domain.*;
import com.smartdroneinspection.contracts.events.RefundReviewEvent;
import com.smartdroneinspection.contracts.repository.*;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class RefundReviewService {
  private final JdbcTemplate db;
  private final ServiceRequestRepository requests;
  private final ServiceRequestOccurrenceRepository occurrences;
  private final InspectorReceivableRepository receivables;
  private final UserAccess users;
  private final ApplicationEventPublisher events;

  @Value("${app.refunds.enabled:false}")
  private boolean enabled;

  public RefundReviewService(
      JdbcTemplate db,
      ServiceRequestRepository requests,
      ServiceRequestOccurrenceRepository occurrences,
      InspectorReceivableRepository receivables,
      UserAccess users,
      ApplicationEventPublisher events) {
    this.db = db;
    this.requests = requests;
    this.occurrences = occurrences;
    this.receivables = receivables;
    this.users = users;
    this.events = events;
  }

  static BusinessException error(String code) {
    return new BusinessException(HttpStatus.CONFLICT, code, code);
  }

  static BusinessException forbidden() {
    return new BusinessException(HttpStatus.FORBIDDEN, "REFUND_ACCESS_DENIED", "Không có quyền");
  }

  private String role(UUID actor, String... allowed) {
    var u = users.findActiveUser(actor).orElseThrow(RefundReviewService::forbidden);
    return Arrays.stream(allowed)
        .filter(u.roles()::contains)
        .findFirst()
        .orElseThrow(RefundReviewService::forbidden);
  }

  static long money(BigDecimal value) {
    return value == null ? 0 : value.longValueExact();
  }

  static boolean paid(ServiceRequestOccurrence o) {
    return "PAID".equals(o.getPaymentStatus().name());
  }

  static boolean cancelled(ServiceRequest r) {
    return "CANCELLED".equals(r.getStatus().name());
  }

  private List<ServiceRequestOccurrence> rows(UUID id) {
    return occurrences.findByRequestIdOrderByOccurrenceIndexAsc(id);
  }

  public record Transfer(
      UUID requestId,
      UUID occurrenceId,
      UUID id,
      long amount,
      String reference,
      Instant confirmedAt) {}

  public Map<String, Object> reconciliation(UUID actor) {
    String who = role(actor, "ADMIN", "MANAGER");
    return db.queryForMap(
"""
with scope as (select id from service_requests where ? or assigned_manager_id=?),
paid as (select p.occurrence_id,p.refunded_amount,i.total_price-coalesce(o.deposit_allocated_amount,0) balance
from service_request_occurrences o join scope s on s.id=o.request_id
join service_payments p on p.occurrence_id=o.id join service_invoices i on i.occurrence_id=o.id where p.payment_status='PAID'),
totals as (select
coalesce((select sum(deposit_amount) from service_request_deposits d join scope s on s.id=d.request_id where deposit_status='PAID'),0)+coalesce((select sum(balance) from paid),0) gross,
coalesce((select sum(amount) from service_refunds f join paid using(occurrence_id) where f.refund_status='COMPLETED'),0)+
coalesce((select sum(approved) from refund_requests v join scope s on s.id=v.request_id where occurrence_id is null and status='COMPLETED'),0) refunded,
coalesce((select sum(platform_commission_adjustment) from service_refunds f join paid using(occurrence_id) where f.refund_status='COMPLETED'),0) commission,
(select count(*) from paid p where p.refunded_amount<>coalesce((select sum(amount) from service_refunds f where f.occurrence_id=p.occurrence_id and f.refund_status='COMPLETED'),0)) mismatch)
select *,gross-refunded net,? enabled from totals
""",
        who.equals("ADMIN"),
        actor,
        enabled);
  }

  public List<Map<String, Object>> impacts(UUID actor) {
    role(actor, "INSPECTOR");
    return db.queryForList(
"""
select v.id,v.occurrence_id,v.inspector_share,v.status,v.decided_at,v.closed_at,
       a.name project,u.full_name customer,o.occurrence_index,
       coalesce(ir.assessed_amount,0)-coalesce((select sum(rc.amount) from inspector_receivable_recoveries rc where rc.receivable_id=ir.id),0) recovery,ir.id is not null assessed
from refund_requests v join service_request_occurrences o on o.id=v.occurrence_id
join service_requests r on r.id=v.request_id
left join assets a on a.id=coalesce(o.asset_id,r.asset_id)
left join users u on u.id=v.customer_id
join service_refunds f on f.id=v.refund_id left join inspector_receivables ir on ir.refund_id=f.id
where o.inspector_id=? and v.status in ('APPROVED','COMPLETED','CANCELLED')
order by coalesce(v.closed_at,v.decided_at) desc,v.id desc
""",
        actor);
  }

  public record Summary(
      long totalValue,
      long totalPaid,
      long totalDue,
      long future,
      long refunded,
      long net,
      long difference,
      int orderCount,
      int overdue,
      int pendingCount,
      List<Transfer> transfers,
      boolean enabled) {}

  @Transactional(readOnly = true)
  public Summary summary(UUID actor) {
    role(actor, "CUSTOMER");
    long total = 0, gross = 0, due = 0, future = 0, refund = 0;
    int count = 0, late = 0, pending = 0;
    var transfers = new ArrayList<Transfer>();
    var now = DemoClock.now();
    for (var r : requests.findByOwnerCustomerIdOrderByCreatedAtDesc(actor)) {
      var list = rows(r.getId());
      long deposit = money(r.getDepositAmount()),
          collected = r.isDepositPaid() ? deposit : 0,
          value = 0,
          open = 0;
      for (var o : list) {
        long price = money(o.getTotalPrice());
        if (paid(o)) {
          long balance = money(o.getRemainingBalanceDue());
          collected += balance;

          for (var f : o.getRefunds())
            if (f.getStatus() == ServiceRefund.RefundStatus.COMPLETED)
              transfers.add(
                  new Transfer(
                      r.getId(),
                      o.getId(),
                      f.getId(),
                      money(f.getAmount()),
                      f.getReference(),
                      f.getCompletedAt()));
        } else if (cancelled(r) || "CANCELLED".equals(o.getStatus().name())) continue;
        else if ("PAYMENT_DUE".equals(o.getPaymentStatus().name())) {
          open += money(o.getRemainingBalanceDue());
          pending++;
          if (o.isPaymentOverdue(now)) late++;
        }
        value += price;
      }
      if (value == 0
          && deposit == 0
          && r.getAcceptedQuoteId() == null
          && r.getContractFileName() == null) continue;
      count++;
      if (cancelled(r)) value = collected;
      else {
        if (list.isEmpty()
            && deposit > 0
            && r.getDepositRate() != null
            && r.getDepositRate().signum() > 0)
          value =
              BigDecimal.valueOf(deposit * 100)
                  .divide(r.getDepositRate(), 0, java.math.RoundingMode.HALF_UP)
                  .longValueExact();
        if ("PENDING".equals(r.getDepositStatus().name()) && deposit > 0) {
          open += deposit;
          pending++;
        }
      }
      total += value;
      gross += collected;
      due += open;
      future += Math.max(0, value - collected - open);
    }
    transfers.addAll(
        db.query(
            "select * from refund_requests where customer_id=? and occurrence_id is null and status='COMPLETED'",
            (rs, i) ->
                new Transfer(
                    rs.getObject("request_id", UUID.class),
                    null,
                    rs.getObject("id", UUID.class),
                    rs.getLong("approved"),
                    rs.getString("transfer_reference"),
                    rs.getTimestamp("transferred_at").toInstant()),
            actor));
    for (var t : transfers) refund += t.amount();
    return new Summary(
        total,
        gross,
        due,
        future,
        refund,
        gross - refund,
        total - gross - due - future,
        count,
        late,
        pending,
        transfers,
        enabled);
  }

  private List<RefundPolicy> policies() {
    return db.query(
        "select * from refund_policy_versions order by effective_at desc",
        (s, i) ->
            new RefundPolicy(
                s.getLong("id"),
                s.getTimestamp("effective_at").toInstant(),
                s.getTimestamp("created_at").toInstant(),
                s.getObject("actor", UUID.class),
                s.getString("note"),
                new RefundPolicy.Rules(
                    s.getInt("payment_days"),
                    s.getInt("deposit_days"),
                    s.getInt("review_days"),
                    s.getInt("payment_percent"),
                    s.getInt("deposit_percent"),
                    s.getLong("ceiling"),
                    s.getBoolean("allow_partial"),
                    s.getBoolean("allow_deposit"),
                    s.getBoolean("alerts"),
                    s.getBoolean("include_deposit"))));
  }

  public List<RefundPolicy> policies(UUID actor) {
    role(actor, "ADMIN");
    return policies();
  }

  public record PolicyInput(
      @NotNull Instant effectiveAt,
      @NotBlank @Size(max = 500) String note,
      @NotNull @Valid RefundPolicy.Rules rules) {}

  public long create(UUID actor, PolicyInput input) {
    role(actor, "ADMIN");
    var now = DemoClock.now();
    if (input.effectiveAt().isBefore(now)) throw error("POLICY_IN_PAST");
    var p = input.rules();
    return db.queryForObject(
        "insert into refund_policy_versions(effective_at,created_at,actor,note,payment_days,deposit_days,review_days,payment_percent,deposit_percent,ceiling,allow_partial,allow_deposit,alerts,include_deposit) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id",
        Long.class,
        Timestamp.from(input.effectiveAt()),
        Timestamp.from(now),
        actor,
        input.note().trim(),
        p.paymentDays(),
        p.depositDays(),
        p.reviewDays(),
        p.paymentPercent(),
        p.depositPercent(),
        p.ceiling(),
        p.allowPartial(),
        p.allowDeposit(),
        p.alerts(),
        p.includeDeposit());
  }

  public record Scope(
      UUID occurrenceId,
      String reference,
      long collected,
      long returned,
      long held,
      long available,
      Instant deadline,
      String blocked,
      long policyId,
      long balance,
      boolean partial) {}

  private Scope scope(ServiceRequest r, ServiceRequestOccurrence o, UUID exclude, Instant now) {
    boolean dep = o == null;
    Instant start = dep ? r.getRefundCancelledAt() : o.getPaymentConfirmedAt();
    var policy =
        policies().stream()
            .filter(p -> start == null || !p.effectiveAt().isAfter(start))
            .findFirst()
            .orElseThrow(() -> error("NO_POLICY"));
    var rules = policy.rules();
    long balance = dep ? 0 : money(o.getRemainingBalanceDue());
    long base =
        dep
            ? money(r.getDepositAmount())
                - rows(r.getId()).stream()
                    .filter(RefundReviewService::paid)
                    .mapToLong(x -> money(x.getTotalPrice()) - money(x.getRemainingBalanceDue()))
                    .sum()
            : rules.includeDeposit() ? money(o.getTotalPrice()) : balance;
    UUID oid = dep ? null : o.getId();
    var reviews =
        db.queryForList(
            "select * from refund_requests where request_id=? and occurrence_id is not distinct from ?::uuid",
            r.getId(),
            oid);
    long returned = 0, held = 0;
    for (var v : reviews) {
      if (v.get("id").equals(exclude)) continue;
      switch ((String) v.get("status")) {
        case "SUBMITTED" -> held += (long) v.get("requested");
        case "APPROVED" -> held += (long) v.get("approved");
        case "COMPLETED" -> {
          if (dep) returned += (long) v.get("approved");
        }
      }
    }
    if (!dep)
      for (var f : o.getRefunds()) {
        if (f.getStatus() == ServiceRefund.RefundStatus.COMPLETED) returned += money(f.getAmount());
        if (f.getStatus() == ServiceRefund.RefundStatus.INITIATED
            && reviews.stream().noneMatch(v -> f.getId().equals(v.get("refund_id"))))
          held += money(f.getAmount());
      }
    Instant deadline = start == null ? null : policy.deadline(dep, start);
    long max = policy.limit(dep, base, returned + held);
    String block =
        dep && (!cancelled(r) || !r.isDepositPaid())
            ? "DEPOSIT_NOT_CANCELLED"
            : dep && !rules.allowDeposit()
                ? "EXCEPTION_DISABLED"
                : start == null || base < 0 || (!dep && money(o.getRefundedAmount()) != returned)
                    ? "RECONCILE"
                    : held > 0
                        ? "ACTIVE_REQUEST"
                        : max == 0
                            ? "LIMIT_REACHED"
                            : exclude == null && now.isAfter(deadline) ? "EXPIRED" : null;
    return new Scope(
        oid,
        dep ? r.getDepositReference() : o.getPaymentReference(),
        base,
        returned,
        held,
        max,
        deadline,
        block,
        policy.id(),
        balance,
        rules.allowPartial());
  }

  private ServiceRequest owned(UUID actor, UUID id) {
    role(actor, "CUSTOMER");
    return requests
        .findWithLockById(id)
        .filter(r -> actor.equals(r.getOwnerCustomerId()))
        .orElseThrow(RefundReviewService::forbidden);
  }

  public List<Scope> eligibility(UUID actor, UUID id) {
    var r = owned(actor, id);
    var result = new ArrayList<Scope>();
    var now = DemoClock.now();
    if (r.isDepositPaid()) result.add(scope(r, null, null, now));
    for (var o : rows(id)) if (paid(o)) result.add(scope(r, o, null, now));
    return result;
  }

  private ServiceRequestOccurrence lock(UUID id, UUID oid) {
    return oid == null
        ? null
        : occurrences
            .findWithLockById(oid)
            .filter(o -> id.equals(o.getRequestId()) && paid(o))
            .orElseThrow(RefundReviewService::forbidden);
  }

  private void validate(Scope s, long amount) {
    if (s.blocked() != null) throw error(s.blocked());
    if (amount <= 0 || amount > s.available() || (!s.partial() && amount != s.available()))
      throw error("INVALID_AMOUNT");
  }

  public record FileInput(
      @NotBlank @Size(max = 200) String filename,
      @NotBlank @Pattern(regexp = "image/jpeg|image/png|application/pdf") String type,
      @NotBlank @Size(max = 7000000) String content) {}

  private void attach(UUID id, String kind, FileInput file) {
    if (file == null) return;
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(file.content());
    } catch (IllegalArgumentException e) {
      throw error("INVALID_DOCUMENT");
    }
    if (bytes.length == 0 || bytes.length > 5242880) throw error("INVALID_DOCUMENT");
    db.update(
        "insert into refund_documents values(?,?,?,?,?)",
        id,
        kind,
        file.filename(),
        file.type(),
        bytes);
  }

  public record Submit(
      @NotNull UUID key,
      UUID occurrenceId,
      @tools.jackson.databind.annotation.JsonDeserialize(using = WholeNumberDeserializer.class)
          @Positive
          long amount,
      @NotBlank @Pattern(regexp = "CANCEL|DELAY|QUALITY|CHARGE|OTHER") String category,
      @NotBlank @Size(max = 2000) String reason,
      @Valid FileInput evidence) {}

  public UUID submit(UUID actor, UUID request, Submit input) {
    if (!enabled) throw error("DISABLED");
    var r = owned(actor, request);
    var previous =
        db.queryForList(
            "select id from refund_requests where submission_key=? and customer_id=? and request_id=?",
            UUID.class,
            input.key(),
            actor,
            request);
    if (!previous.isEmpty()) return previous.getFirst();
    var o = lock(request, input.occurrenceId());
    var now = DemoClock.now();
    var s = scope(r, o, null, now);
    validate(s, input.amount());
    var id = UUID.randomUUID();
    var policy = policies().stream().filter(p -> p.id() == s.policyId()).findFirst().orElseThrow();
    db.update(
        "insert into refund_requests(id,request_id,occurrence_id,policy_id,customer_id,requested,category,reason,submitted_at,deadline,review_by,status,submission_key) values(?,?,?,?,?,?,?,?,?,?,?,'SUBMITTED',?)",
        id,
        request,
        s.occurrenceId(),
        s.policyId(),
        actor,
        input.amount(),
        input.category(),
        input.reason().strip(),
        Timestamp.from(now),
        Timestamp.from(s.deadline()),
        Timestamp.from(now.plus(Duration.ofDays(policy.rules().reviewDays()))),
        input.key());
    attach(id, "EVIDENCE", input.evidence());
    notify(id, actor, "CUSTOMER", "SUBMITTED", input.amount(), "");
    if (r.getAssignedManagerId() != null)
      notify(id, r.getAssignedManagerId(), "MANAGER", "SUBMITTED", input.amount(), "");
    else
      for (var admin : users.listActiveAdmins())
        notify(id, admin.id(), "ADMIN", "SUBMITTED", input.amount(), "Chưa có quản lý phụ trách");
    return id;
  }

  private void notify(
      UUID id, UUID recipient, String role, String status, long amount, String note) {
    if (recipient != null)
      events.publishEvent(new RefundReviewEvent(id, recipient, role, status, amount, note));
  }

  private static final String SELECT =
"""
select v.*,r.description,r.assigned_manager_id,a.deposit_amount,a.balance_amount,
exists(select 1 from refund_documents d where d.review_id=v.id and kind='EVIDENCE') evidence,
exists(select 1 from refund_documents d where d.review_id=v.id and kind='RECEIPT') receipt
from refund_requests v join service_requests r on r.id=v.request_id
left join refund_allocations a on a.review_id=v.id
""";

  private List<Map<String, Object>> visible(UUID actor, UUID id, String status, int page) {
    String who = role(actor, "CUSTOMER", "MANAGER", "ADMIN");
    String filter =
        switch (who) {
          case "CUSTOMER" -> "v.customer_id=?";
          case "MANAGER" -> "r.assigned_manager_id=?";
          default -> "?::uuid is not null";
        };
    var all =
        db.queryForList(
            SELECT
                + " where "
                + filter
                + " and (?::uuid is null or v.id=?) and (?::text is null or v.status=?) order by v.submitted_at desc,v.id limit 21 offset ?",
            actor,
            id,
            id,
            status,
            status,
            20L * Math.max(0, page));
    for (var v : all) {
      if (who.equals("CUSTOMER"))
        for (String k :
            List.of(
                "internal_note",
                "inspector_share",
                "commission_share",
                "submission_key",
                "reminded_at")) v.remove(k);
      if (v.get("occurrence_id") != null && !who.equals("CUSTOMER")) {
        var o = occurrences.findById((UUID) v.get("occurrence_id")).orElseThrow();
        v.put("payout", o.getPayoutStatus());
        v.put("transfer_due", o.getInspectorPayoutTransferDue());
        v.put("commission", o.getCommissionAmount());
        v.put("payment_reference", o.getPaymentReference());
      }
    }
    return all;
  }

  public List<Map<String, Object>> list(UUID actor, String status, int page) {
    return visible(actor, null, status, page);
  }

  public Map<String, Object> detail(UUID actor, UUID id) {
    return visible(actor, id, null, 0).stream()
        .findFirst()
        .orElseThrow(RefundReviewService::forbidden);
  }

  @Transactional(readOnly = true)
  public byte[] refundConfirmation(UUID actor, UUID id) throws java.io.IOException {
    var review = detail(actor, id);
    if (!"COMPLETED".equals(review.get("status"))) throw error("INVALID_STATE");
    return db.queryForObject(
            """
        select v.request_id, v.approved, v.transfer_reference, v.transferred_at,
               u.full_name, a.name, f.deposit_amount, f.balance_amount
        from refund_requests v join service_requests r on r.id=v.request_id
        join users u on u.id=v.customer_id
        left join service_request_occurrences o on o.id=v.occurrence_id
        left join assets a on a.id=coalesce(o.asset_id,r.asset_id)
        left join refund_allocations f on f.review_id=v.id
        where v.id=? and v.status='COMPLETED'
        """,
            (rs, index) ->
                new RefundConfirmationRenderer(
                    id,
                    rs.getObject("request_id", UUID.class),
                    rs.getString("full_name"),
                    rs.getString("name"),
                    rs.getBigDecimal("approved"),
                    rs.getBigDecimal("deposit_amount"),
                    rs.getBigDecimal("balance_amount"),
                    rs.getTimestamp("transferred_at").toInstant(),
                    rs.getString("transfer_reference")),
            id)
        .render();
  }

  public byte[] document(UUID actor, UUID id, String kind) {
    detail(actor, id);
    return db.queryForObject(
        "select content from refund_documents where review_id=? and kind=?",
        byte[].class,
        id,
        kind);
  }

  public record Decision(
      @NotNull @Pattern(regexp = "APPROVE|REJECT|COMPLETE|CANCEL") String action,
      @tools.jackson.databind.annotation.JsonDeserialize(using = WholeNumberDeserializer.class)
          @PositiveOrZero
          long amount,
      @tools.jackson.databind.annotation.JsonDeserialize(using = WholeNumberDeserializer.class)
          @PositiveOrZero
          long inspector,
      @tools.jackson.databind.annotation.JsonDeserialize(using = WholeNumberDeserializer.class)
          @PositiveOrZero
          long commission,
      @Size(max = 2000) String note,
      @Size(max = 2000) String internal,
      @Size(max = 255) String reference,
      Instant transferredAt,
      @Valid FileInput receipt) {}

  public UUID decide(UUID actor, UUID id, Decision d) {
    role(actor, "MANAGER");
    UUID request =
        db.queryForObject("select request_id from refund_requests where id=?", UUID.class, id);
    var r =
        requests
            .findWithLockById(request)
            .filter(x -> actor.equals(x.getAssignedManagerId()))
            .orElseThrow(RefundReviewService::forbidden);
    var v = db.queryForMap("select * from refund_requests where id=? for update", id);
    var o = lock(request, (UUID) v.get("occurrence_id"));
    var now = DemoClock.now();
    var at = Timestamp.from(now);
    boolean first = Set.of("APPROVE", "REJECT").contains(d.action());
    String note = Objects.toString(d.note(), "").strip();
    long asked = (long) v.get("requested");
    long amount = first ? d.amount() : (long) Objects.requireNonNullElse(v.get("approved"), 0L);
    if (!(first ? "SUBMITTED" : "APPROVED").equals(v.get("status"))) throw error("INVALID_STATE");
    if ((d.action().equals("REJECT") || d.action().equals("CANCEL") || first && amount < asked)
        && note.isEmpty()) throw error("REASON_REQUIRED");
    String status;
    try {
      switch (d.action()) {
        case "REJECT" -> {
          status = "REJECTED";
          amount = asked;
          db.update(
              "update refund_requests set status='REJECTED',decision_note=?,internal_note=?,decided_at=?,decided_by=? where id=?",
              note,
              d.internal(),
              at,
              actor,
              id);
        }
        case "APPROVE" -> {
          status = "APPROVED";
          var s = scope(r, o, id, now);
          validate(s, amount);
          if (amount > asked
              || d.inspector() > amount
              || d.commission() > amount - d.inspector()
              || o == null && (d.inspector() + d.commission() != 0))
            throw error("INVALID_ALLOCATION");
          UUID refund = null;
          if (o != null) {
            boolean sent = "PAID".equals(String.valueOf(o.getPayoutStatus()));
            if (!sent && d.inspector() > money(o.getInspectorPayoutTransferDue())
                || d.commission()
                        + o.getRefunds().stream()
                            .filter(f -> f.getStatus() == ServiceRefund.RefundStatus.COMPLETED)
                            .mapToLong(f -> money(f.getPlatformCommissionAdjustment()))
                            .sum()
                    > money(o.getCommissionAmount())) throw error("INVALID_ALLOCATION");
            var f =
                o.initiateRefund(
                    BigDecimal.valueOf(amount),
                    id.toString(),
                    "MF4 " + id,
                    BigDecimal.valueOf(sent ? d.inspector() : 0),
                    BigDecimal.valueOf(sent ? amount - d.inspector() : 0),
                    actor);
            o.holdForReview();
            occurrences.flush();
            refund = Objects.requireNonNull(f.getId());
          } else db.update("insert into deposit_refunds values(?,?,'INITIATED')", id, amount);
          long balance = Math.min(amount, Math.max(0, s.balance() - s.returned()));
          db.update("insert into refund_allocations values(?,?,?)", id, amount - balance, balance);
          db.update(
              "update refund_requests set status='APPROVED',approved=?,decision_note=?,internal_note=?,decided_at=?,decided_by=?,refund_id=?,inspector_share=?,commission_share=? where id=?",
              amount,
              note,
              d.internal(),
              at,
              actor,
              refund,
              d.inspector(),
              d.commission(),
              id);
        }
        case "CANCEL" -> {
          status = "CANCELLED";
          if (o != null) o.cancelRefund((UUID) v.get("refund_id"), note, actor);
          else db.update("update deposit_refunds set status='CANCELLED' where id=?", id);
          db.update(
              "update refund_requests set status='CANCELLED',cancellation_reason=?,closed_by=?,closed_at=? where id=?",
              note,
              actor,
              at,
              id);
        }
        default -> {
          status = "COMPLETED";
          validate(scope(r, o, id, now), amount);
          String ref = Objects.toString(d.reference(), "").strip();
          if (ref.isEmpty()
              || d.receipt() == null
              || d.transferredAt() == null
              || d.transferredAt().isAfter(now)
              || d.transferredAt()
                  .isBefore(
                      ((Timestamp) v.get("decided_at"))
                          .toInstant()
                          .truncatedTo(java.time.temporal.ChronoUnit.SECONDS)))
            throw error("INVALID_TRANSFER");
          guardReference(db, ref);
          long inspector = (long) v.get("inspector_share"),
              commission = (long) v.get("commission_share");
          if (o != null)
            o.completeRefund(
                (UUID) v.get("refund_id"),
                BigDecimal.valueOf(inspector),
                BigDecimal.valueOf(commission),
                BigDecimal.valueOf(amount - inspector - commission),
                ref,
                actor,
                receivables);
          else db.update("update deposit_refunds set status='COMPLETED' where id=?", id);
          attach(id, "RECEIPT", d.receipt());
          db.update(
              "update refund_requests set status='COMPLETED',transfer_reference=?,transferred_at=?,closed_at=?,closed_by=? where id=?",
              ref,
              Timestamp.from(d.transferredAt()),
              at,
              actor,
              id);
          note = ref + " · " + d.transferredAt().atZone(DemoClock.DEFAULT_ZONE).toLocalDate();
        }
      }
    } catch (IllegalArgumentException | IllegalStateException e) {
      throw error("REFUND_ALLOCATION_CONFLICT");
    }
    notify(id, r.getOwnerCustomerId(), "CUSTOMER", status, amount, note);
    if (o != null && !status.equals("REJECTED"))
      notify(
          id,
          o.getInspectorId(),
          "INSPECTOR",
          status,
          first ? d.inspector() : (long) v.get("inspector_share"),
          "");
    return id;
  }

  static void guardReference(JdbcTemplate db, String ref) {
    db.queryForList("select pg_advisory_xact_lock(hashtext(lower(?)))", ref);
    if (db.queryForObject(
        "select exists(select 1 from service_refunds where lower(refund_reference)=lower(?) union all select 1 from refund_requests where lower(transfer_reference)=lower(?))",
        Boolean.class,
        ref,
        ref)) throw error("DUPLICATE_TRANSFER");
  }

  @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000)
  public void remind() {
    var now = Timestamp.from(DemoClock.now());
    for (var v :
        db.queryForList(
            "update refund_requests v set reminded_at=? from refund_policy_versions p,service_requests r where r.id=v.request_id and p.id=v.policy_id and p.alerts and v.status='SUBMITTED' and v.review_by<? and v.reminded_at is null returning v.id,r.assigned_manager_id,v.requested",
            now,
            now)) {
      UUID id = (UUID) v.get("id");
      long amount = (long) v.get("requested");
      notify(id, (UUID) v.get("assigned_manager_id"), "MANAGER", "OVERDUE", amount, "");
      for (var admin : users.listActiveAdmins())
        notify(id, admin.id(), "ADMIN", "OVERDUE", amount, "");
    }
  }
}
