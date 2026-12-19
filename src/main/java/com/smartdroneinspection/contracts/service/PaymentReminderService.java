package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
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

  public PaymentReminderService(
      ServiceRequestOccurrenceRepository occurrences,
      ServiceRequestRepository requests,
      PaymentDueProperties properties,
      ApplicationEventPublisher events,
      TransactionTemplate transactions) {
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
    int[] offsets = now.toLocalTime().isBefore(MORNING) ? new int[] {0} : new int[] {0, 1, 3};
    for (int offset : offsets) {
      var day = today.plusDays(offset);
      for (UUID id :
          occurrences.findPaymentReminderIds(
              day.atStartOfDay(VN).toInstant(), day.plusDays(1).atStartOfDay(VN).toInstant())) {
        try {
          transactions.executeWithoutResult(tx -> checkLocked(id, clock));
        } catch (RuntimeException ex) {
          log.error("Payment reminder failed for occurrence {}", id, ex);
        }
      }
    }
  }

  // A one- or three-day term may begin after today's scheduled scan.
  @ApplicationModuleListener
  public void afterAcceptance(CustomerReportAcceptedEvent event) {
    if (!properties.enabled() || event.paymentDueAt() == null) return;
    var dueDay = event.paymentDueAt().atZone(VN).toLocalDate();
    if (!dueDay.isAfter(DemoClock.now().atZone(VN).toLocalDate().plusDays(3))) {
      checkLocked(event.occurrenceId(), Clock.fixed(DemoClock.now(), VN));
    }
  }

  private void checkLocked(UUID id, Clock clock) {
    occurrences.findWithLockById(id).ifPresent(o -> remind(o, clock.instant()));
  }

  void remind(ServiceRequestOccurrence o, Instant now) {
    Instant due = o.getPaymentDueAt();
    if (due == null
        || now.isAfter(due)
        || o.getStatus() == OccurrenceStatus.CANCELLED
        || o.getPaymentStatus() != OccurrencePaymentStatus.PAYMENT_DUE) return;
    var local = now.atZone(VN);
    var deadline = due.atZone(VN);
    int days = (int) ChronoUnit.DAYS.between(local.toLocalDate(), deadline.toLocalDate());
    if (days != 0 && days != 1 && days != 3) return;
    boolean earlyDeadline = days == 0 && !deadline.toLocalTime().isAfter(MORNING);
    if (!earlyDeadline && local.toLocalTime().isBefore(MORNING)) return;
    var balance = o.getRemainingBalanceDue();
    if (balance == null || balance.signum() <= 0) return;
    requests
        .findById(o.getRequestId())
        .map(ServiceRequest::getOwnerCustomerId)
        .ifPresent(
            customer ->
                events.publishEvent(
                    new PaymentReminderEvent(
                        o.getId(),
                        o.getRequestId(),
                        o.getOccurrenceIndex(),
                        o.getInspectionId(),
                        customer,
                        due,
                        balance,
                        days)));
  }
}
