package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentDueExpiryServiceTest {
  @Test
  void disabledScanSkipsScheduledAndDemoClockRuns() {
    var repo =
        mock(
            com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository.class);
    var job =
        new PaymentDueExpiryService(
            repo,
            null,
            new PaymentDueProperties(java.time.Duration.ofDays(7), false),
            null,
            null,
            null);
    job.scanOverduePayments();
    assertThat(job.runOnce(Instant.parse("2026-12-09T01:15:00Z")).overdueNotified()).isZero();
    org.mockito.Mockito.verifyNoInteractions(repo);
  }

  @Test
  void usesVietnamCalendarAndStopsForClosedBalances() {
    var o = mock(ServiceRequestOccurrence.class);
    var now = Instant.parse("2027-01-07T01:15:00Z");
    when(o.getPaymentDueAt()).thenReturn(Instant.parse("2026-12-08T16:59:00Z"));
    when(o.isPaymentOverdue(now)).thenReturn(true);
    when(o.getRemainingBalanceDue()).thenReturn(java.math.BigDecimal.TEN);
    assertThat(PaymentDueExpiryService.daysOverdue(o, now)).isEqualTo(30);
    when(o.getRemainingBalanceDue()).thenReturn(java.math.BigDecimal.ZERO);
    assertThat(PaymentDueExpiryService.daysOverdue(o, now)).isZero();
    when(o.getRemainingBalanceDue()).thenReturn(java.math.BigDecimal.TEN);
    when(o.getStatus()).thenReturn(ServiceRequestOccurrence.OccurrenceStatus.CANCELLED);
    assertThat(PaymentDueExpiryService.daysOverdue(o, now)).isZero();
  }

  @Test
  void warnsOnlyForOutstandingInspectorAmount() {
    var o = mock(ServiceRequestOccurrence.class);
    var users = mock(com.smartdroneinspection.users.UserAccess.class);
    var now = Instant.now();
    var inspector = UUID.randomUUID();
    when(o.getInspectorId()).thenReturn(inspector);
    when(o.getPayoutStatus()).thenReturn(ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING);
    when(o.getInspectorPayoutTransferDue()).thenReturn(java.math.BigDecimal.TEN);
    when(o.isPayoutHeldForRefund()).thenReturn(true);
    assertThat(PaymentDueExpiryService.advanceStatus(o, now, users).name()).isEqualTo("HELD");
    when(o.isPayoutHeldForRefund()).thenReturn(false);
    assertThat(PaymentDueExpiryService.advanceStatus(o, now, users).name()).isEqualTo("CONFLICT");
    when(o.isOverduePayoutAdvanceEligible(now)).thenReturn(true);
    assertThat(PaymentDueExpiryService.advanceStatus(o, now, users).name())
        .isEqualTo("MISSING_BANK");
    when(o.getInspectorPayoutTransferDue()).thenReturn(java.math.BigDecimal.ZERO);
    assertThat(PaymentDueExpiryService.advanceStatus(o, now, users).name()).isEqualTo("NONE");
    when(o.getInspectorPayoutTransferDue()).thenReturn(java.math.BigDecimal.TEN);
    when(o.getPayoutStatus()).thenReturn(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(PaymentDueExpiryService.advanceStatus(o, now, users).name()).isEqualTo("NONE");
  }
}
