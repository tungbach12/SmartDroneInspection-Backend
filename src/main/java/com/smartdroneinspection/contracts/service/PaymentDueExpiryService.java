package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrenceStatus;
import com.smartdroneinspection.contracts.events.PaymentOverdueEvent;
import com.smartdroneinspection.contracts.events.PaymentOverdueEvent.AdvanceStatus;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.DemoClockUpdatedEvent;
import com.smartdroneinspection.users.UserAccess;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@EnableConfigurationProperties(PaymentDueProperties.class)
public class PaymentDueExpiryService {
  private static final Logger log = LoggerFactory.getLogger(PaymentDueExpiryService.class);
  static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
  private final PaymentPolicyService policies;
  private final ServiceRequestOccurrenceRepository occurrences;
  private final ServiceRequestRepository requests;
  private final PaymentDueProperties properties;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transactions;
  private final UserAccess users;

  public PaymentDueExpiryService(
      ServiceRequestOccurrenceRepository occurrences,
      ServiceRequestRepository requests,
      PaymentDueProperties properties,
      ApplicationEventPublisher events,
      TransactionTemplate transactions,
      UserAccess users,
      PaymentPolicyService policies) {
    this.policies = policies;
    this.occurrences = occurrences;
    this.requests = requests;
    this.properties = properties;
    this.events = events;
    this.transactions = transactions;
    this.users = users;
  }

  public record Summary(int overdueNotified, int skipped) {}

  @Scheduled(cron = "${app.payment-due.expiry-cron:0 15 8 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void scanOverduePayments() {
    runOnce(DemoClock.now());
  }

  @EventListener
  public void onDemoClockUpdated(DemoClockUpdatedEvent event) {
    runOnce(event.effectiveNow());
  }

  public Summary runOnce(Instant now) {
    if (!properties.enabled()
        || now == null
        || now.atZone(VN).toLocalTime().isBefore(LocalTime.of(8, 15))) return new Summary(0, 0);
    var today = now.atZone(VN).toLocalDate();
    int notified = 0, skipped = 0;
    var policy = policies.current();
    var milestones = new java.util.TreeSet<Integer>();
    // Reconciliation is a business action even if all reminders are disabled.
    milestones.add(policy.restrictionDays());
    for (var rule : policy.reminders()) {
      if (rule.enabled() && rule.offset() > 0) milestones.add(rule.offset());
    }
    for (int days : milestones) {
      var due = today.minusDays(days);
      for (UUID id :
          occurrences.findPaymentReminderIds(
              due.atStartOfDay(VN).toInstant(), due.plusDays(1).atStartOfDay(VN).toInstant())) {
        try {
          if (Boolean.TRUE.equals(transactions.execute(tx -> dispatch(id, now, days, policy))))
            notified++;
          else skipped++;
        } catch (RuntimeException ex) {
          skipped++;
          log.error("Overdue notification failed for occurrence {}", id, ex);
        }
      }
    }
    return new Summary(notified, skipped);
  }

  static boolean hasOverdueBalance(ServiceRequestOccurrence o, Instant now) {
    return o.getStatus() != OccurrenceStatus.CANCELLED
        && o.getPaymentDueAt() != null
        && o.isPaymentOverdue(now)
        && o.getRemainingBalanceDue() != null
        && o.getRemainingBalanceDue().signum() > 0;
  }

  static int daysOverdue(ServiceRequestOccurrence o, Instant now) {
    if (!hasOverdueBalance(o, now)) return 0;
    return (int)
        ChronoUnit.DAYS.between(
            o.getPaymentDueAt().atZone(VN).toLocalDate(), now.atZone(VN).toLocalDate());
  }

  static AdvanceStatus advanceStatus(ServiceRequestOccurrence o, Instant now, UserAccess users) {
    if (o.getPayoutStatus() == null
        || o.getPayoutStatus() == OccurrencePayoutStatus.PAID
        || o.getInspectorId() == null
        || o.getInspectorPayoutTransferDue() == null
        || o.getInspectorPayoutTransferDue().signum() <= 0) return AdvanceStatus.NONE;
    if (!o.isOverduePayoutAdvanceEligible(now)
        || (o.getCurrency() != null && !"VND".equalsIgnoreCase(o.getCurrency())))
      return AdvanceStatus.CONFLICT;
    if (users
        .findInspectorPayoutBankDetails(o.getInspectorId())
        .filter(UserAccess.PayoutBankDetails::isComplete)
        .isEmpty()) return AdvanceStatus.MISSING_BANK;
    return o.getPayoutOrderCode() != null ? AdvanceStatus.PENDING : AdvanceStatus.READY;
  }

  private boolean dispatch(UUID id, Instant now, int days, PaymentPolicy policy) {
    var o = occurrences.findWithLockById(id).orElse(null);
    if (o == null || daysOverdue(o, now) != days) return false;
    var last = o.getPaymentOverdueNotifiedAt();
    if (last != null && last.atZone(VN).toLocalDate().equals(now.atZone(VN).toLocalDate()))
      return false;
    var request = requests.findById(o.getRequestId()).orElseThrow();
    var recipients = policy.recipients(days);
    var status =
        days >= policy.advanceDays() && recipients.contains("MANAGER")
            ? advanceStatus(o, now, users)
            : AdvanceStatus.NONE;
    events.publishEvent(
        new PaymentOverdueEvent(
            id,
            o.getRequestId(),
            o.getOccurrenceIndex(),
            o.getInspectionId(),
            request.getOwnerCustomerId(),
            request.getAssignedManagerId(),
            o.getPaymentDueAt(),
            o.getRemainingBalanceDue(),
            days,
            o.getInspectorId(),
            status,
            status == AdvanceStatus.PENDING ? o.getPayoutOrderCode() : null,
            o.getInspectorPayoutTransferDue(),
            recipients,
            policy.planDays(),
            policy.restrictionDays()));
    if (recipients.isEmpty()) return false;
    o.markOverdueNotified(now);
    return true;
  }
}
