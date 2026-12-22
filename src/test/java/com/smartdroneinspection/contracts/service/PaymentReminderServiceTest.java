package com.smartdroneinspection.contracts.service;

import static org.mockito.Mockito.*;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrenceStatus;
import com.smartdroneinspection.contracts.events.PaymentReminderEvent;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;

class PaymentReminderServiceTest {
  final ServiceRequestOccurrence occurrence = mock(ServiceRequestOccurrence.class);
  final ServiceRequestRepository requests = mock(ServiceRequestRepository.class);
  final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  final PaymentReminderService service =
      new PaymentReminderService(
          mock(ServiceRequestOccurrenceRepository.class),
          requests,
          new PaymentDueProperties(),
          events,
          mock(TransactionTemplate.class),
          mock(PaymentPolicyService.class));
  final Instant due = Instant.parse("2026-12-08T03:00:00Z");

  PaymentReminderServiceTest() {
    when(occurrence.getPaymentDueAt()).thenReturn(due);
    when(occurrence.getPaymentStatus()).thenReturn(OccurrencePaymentStatus.PAYMENT_DUE);
    when(occurrence.getRemainingBalanceDue()).thenReturn(BigDecimal.TEN);
    when(occurrence.getRequestId()).thenReturn(UUID.randomUUID());
  }

  @ParameterizedTest
  @CsvSource({
    "2026-12-05T01:15:00Z,3", "2026-12-07T01:15:00Z,1",
    "2026-12-08T01:15:00Z,0", "2026-12-08T03:00:00Z,0",
    "2026-12-05T01:14:59Z,-1", "2026-12-06T01:15:00Z,-1",
    "2026-12-07T17:00:00Z,-1", "2026-12-08T03:00:01Z,-1"
  })
  void followsVietnamCalendar(String instant, int days) {
    UUID customer = UUID.randomUUID();
    ServiceRequest request = mock(ServiceRequest.class);
    when(request.getOwnerCustomerId()).thenReturn(customer);
    when(requests.findById(occurrence.getRequestId())).thenReturn(Optional.of(request));
    service.remind(occurrence, Instant.parse(instant), PaymentPolicy.defaults());
    if (days < 0) verifyNoInteractions(events);
    else
      verify(events)
          .publishEvent(
              new PaymentReminderEvent(
                  null,
                  occurrence.getRequestId(),
                  0,
                  null,
                  customer,
                  due,
                  BigDecimal.TEN,
                  days,
                  null,
                  java.util.Set.of("CUSTOMER")));
  }

  @Test
  void earlyDeadlineStartsAtMidnight() {
    when(occurrence.getPaymentDueAt()).thenReturn(Instant.parse("2026-12-08T00:00:00Z"));
    service.remind(occurrence, Instant.parse("2026-12-07T17:00:00Z"), PaymentPolicy.defaults());
    verify(requests).findById(occurrence.getRequestId());
  }

  @Test
  void skipsSettledCancelledAndZeroBalances() {
    when(occurrence.getPaymentStatus()).thenReturn(OccurrencePaymentStatus.PAID);
    service.remind(occurrence, due, PaymentPolicy.defaults());
    when(occurrence.getPaymentStatus()).thenReturn(OccurrencePaymentStatus.PAYMENT_DUE);
    when(occurrence.getStatus()).thenReturn(OccurrenceStatus.CANCELLED);
    service.remind(occurrence, due, PaymentPolicy.defaults());
    when(occurrence.getStatus()).thenReturn(OccurrenceStatus.ASSIGNED);
    when(occurrence.getRemainingBalanceDue()).thenReturn(BigDecimal.ZERO);
    service.remind(occurrence, due, PaymentPolicy.defaults());
    verifyNoInteractions(requests, events);
  }
}
