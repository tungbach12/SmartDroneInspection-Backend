package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrenceStatus;
import com.smartdroneinspection.contracts.events.CustomerReportAcceptedEvent;
import com.smartdroneinspection.contracts.events.PaymentReminderEvent;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.DemoClockUpdatedEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PaymentReminderService {
  private static final Logger log = LoggerFactory.getLogger(PaymentReminderService.class);
  private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final LocalTime MORNING = LocalTime.of(8, 15);
  private final ServiceRequestOccurrenceRepository occurrences;
  private final ServiceRequestRepository requests;
  private final PaymentDueProperties properties;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transactions;
  private final PaymentPolicyService policies;

  public PaymentReminderService(
      ServiceRequestOccurrenceRepository occurrences,
      ServiceRequestRepository requests,
      PaymentDueProperties properties,
      ApplicationEventPublisher events,
      TransactionTemplate transactions,
      PaymentPolicyService policies) {
    this.policies = policies;
    this.occurrences = occurrences;
    this.requests = requests;
    this.properties = properties;
    this.events = events;
    this.transactions = transactions;
  }

  @Scheduled(cron = "0 0 0 * * *", zone = "Asia/Ho_Chi_Minh")
  @Scheduled(cron = "0 15 8 * * *", zone = "Asia/Ho_Chi_Minh")
  public void scan() {
    scanWithClock(Clock.fixed(DemoClock.now(), VN));
  }

  @EventListener
  public void onDemoClockUpdated(DemoClockUpdatedEvent event) {
    if (event.effectiveNow() != null) {
      scanWithClock(Clock.fixed(event.effectiveNow(), VN));
    }
  }

  public void scanWithClock(Clock clock) {
    if (!properties.enabled()) return;
    var now = clock.instant().atZone(VN);
    var today = now.toLocalDate();
    var policy = policies.current();
    for (var rule : policy.reminders()) {
      if (!rule.enabled() || rule.offset() > 0) continue;
      int offset = -rule.offset();
      if (offset != 0 && now.toLocalTime().isBefore(MORNING)) continue;
      var day = today.plusDays(offset);
      for (UUID id :
          occurrences.findPaymentReminderIds(
              day.atStartOfDay(VN).toInstant(), day.plusDays(1).atStartOfDay(VN).toInstant())) {
        try {
          transactions.executeWithoutResult(tx -> checkLocked(id, clock, policy));
        } catch (RuntimeException ex) {
          log.error("Payment reminder failed for occurrence {}", id, ex);
        }
      }
    }
  }

  // A term may begin after the scheduled scan for its first reminder.
  @ApplicationModuleListener
  public void afterAcceptance(CustomerReportAcceptedEvent event) {
    if (!properties.enabled() || event.paymentDueAt() == null) return;
    var dueDay = event.paymentDueAt().atZone(VN).toLocalDate();
    var policy = policies.current();
    var now = DemoClock.now();
    int offset = (int) ChronoUnit.DAYS.between(dueDay, now.atZone(VN).toLocalDate());
    if (offset <= 0 && !policy.recipients(offset).isEmpty()) {
      checkLocked(event.occurrenceId(), Clock.fixed(now, VN), policy);
    }
  }

  private void checkLocked(UUID id, Clock clock, PaymentPolicy policy) {
    occurrences.findWithLockById(id).ifPresent(o -> remind(o, clock.instant(), policy));
  }

  void remind(ServiceRequestOccurrence o, Instant now, PaymentPolicy policy) {
    Instant due = o.getPaymentDueAt();
    if (due == null
        || now.isAfter(due)
        || o.getStatus() == OccurrenceStatus.CANCELLED
        || o.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE) return;
    var local = now.atZone(VN);
    var deadline = due.atZone(VN);
    int days = (int) ChronoUnit.DAYS.between(local.toLocalDate(), deadline.toLocalDate());
    var recipients = policy.recipients(-days);
    if (recipients.isEmpty()) return;
    boolean earlyDeadline = days == 0 && !deadline.toLocalTime().isAfter(MORNING);
    if (!earlyDeadline && local.toLocalTime().isBefore(MORNING)) return;
    var balance = o.getRemainingBalanceDue();
    if (balance == null || balance.signum() <= 0) return;
    requests
        .findById(o.getRequestId())
        .ifPresent(
            request ->
                events.publishEvent(
                    new PaymentReminderEvent(
                        o.getId(),
                        o.getRequestId(),
                        o.getOccurrenceIndex(),
                        o.getInspectionId(),
                        request.getOwnerCustomerId(),
                        due,
                        balance,
                        days,
                        request.getAssignedManagerId(),
                        recipients)));
  }
}
