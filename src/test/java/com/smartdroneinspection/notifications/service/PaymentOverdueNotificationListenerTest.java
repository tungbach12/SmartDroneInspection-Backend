package com.smartdroneinspection.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.contracts.events.PaymentOverdueEvent;
import com.smartdroneinspection.contracts.events.PaymentReminderEvent;
import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.users.UserAccess;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentOverdueNotificationListenerTest {

  private static final UUID OCCURRENCE_ID = UUID.randomUUID();
  private static final UUID INSPECTION_ID = UUID.randomUUID();
  private static final UUID REQUEST_ID = UUID.randomUUID();
  private static final UUID CUSTOMER_ID = UUID.randomUUID();
  private static final Instant DUE_AT = Instant.parse("2026-11-10T03:00:00Z");

  @Mock private NotificationRepository notifications;
  @Mock private UserAccess userAccess;

  private PaymentOverdueNotificationListener listener;

  @BeforeEach
  void setUp() {
    listener = new PaymentOverdueNotificationListener(notifications, userAccess);
  }

  @Test
  void remindersAreCustomerOnlyAndUniquePerMilestone() {
    for (int days : List.of(3, 1, 0)) {
      var event =
          new PaymentReminderEvent(
              OCCURRENCE_ID,
              REQUEST_ID,
              2,
              INSPECTION_ID,
              CUSTOMER_ID,
              DUE_AT,
              new java.math.BigDecimal("700000"),
              days,
              null,
              Set.of("CUSTOMER"));
      String key = "PAYMENT_REMINDER:" + OCCURRENCE_ID + ":" + days + ":" + CUSTOMER_ID;
      when(notifications.existsByDeduplicationKey(key)).thenReturn(false, true);
      listener.onPaymentReminder(event);
      listener.onPaymentReminder(event);
      verify(notifications)
          .saveAndFlush(
              argThat(
                  n ->
                      key.equals(n.getDeduplicationKey())
                          && CUSTOMER_ID.equals(n.getRecipientUserId())
                          && n.getBody().contains("700,000 VND")
                          && n.getBody().contains("10:00 10/11/2026")
                          && n.getTargetPath()
                              .equals("/client/inspections/" + INSPECTION_ID + "/settlement")));
    }
    verify(notifications, times(3)).saveAndFlush(any());
    verifyNoInteractions(userAccess);
  }

  @Test
  void pendingTransferRequiresReconciliationAndIsPrivate() {
    UUID manager = UUID.randomUUID();
    when(userAccess.findActiveUser(manager))
        .thenReturn(java.util.Optional.of(new UserAccess.ActiveUser(manager, Set.of("MANAGER"))));
    var e =
        new PaymentOverdueEvent(
            OCCURRENCE_ID,
            REQUEST_ID,
            2,
            INSPECTION_ID,
            CUSTOMER_ID,
            manager,
            DUE_AT,
            java.math.BigDecimal.TEN,
            3,
            UUID.randomUUID(),
            PaymentOverdueEvent.AdvanceStatus.PENDING,
            123L,
            java.math.BigDecimal.ONE,
            Set.of("MANAGER", "CUSTOMER"),
            15,
            30);
    listener.onPaymentOverdue(e);
    var captor = ArgumentCaptor.forClass(Notification.class);
    verify(notifications, times(3)).saveAndFlush(captor.capture());
    var alerts = captor.getAllValues();
    assertThat(alerts)
        .filteredOn(n -> n.getRecipientUserId().equals(CUSTOMER_ID))
        .singleElement()
        .satisfies(
            n -> {
              assertThat(n.getBody()).doesNotContain("Inspector", "SDIPAY");
              assertThat(n.getTitle()).contains("3 ngày");
            });
    assertThat(alerts)
        .filteredOn(n -> n.getEventType().equals("INSPECTOR_ADVANCE_REMINDER"))
        .singleElement()
        .satisfies(
            n -> {
              assertThat(n.getRecipientUserId()).isEqualTo(manager);
              assertThat(n.getBody()).contains("SDIPAY123", "SePay", "sao kê");
              assertThat(n.getTargetPath())
                  .isEqualTo("/manager/inspections/" + INSPECTION_ID + "/payout");
            });
  }

  @Test
  void noBroadcastToOtherManagersOrEarlyAdmins() {
    listener.onPaymentOverdue(
        new PaymentOverdueEvent(
            OCCURRENCE_ID,
            REQUEST_ID,
            2,
            null,
            CUSTOMER_ID,
            null,
            DUE_AT,
            java.math.BigDecimal.TEN,
            7,
            null,
            PaymentOverdueEvent.AdvanceStatus.NONE,
            null,
            null,
            Set.of("MANAGER"),
            15,
            30));
    verifyNoInteractions(userAccess, notifications);
  }

  @Test
  void customOverdueDateOnlyNotifiesSelectedCustomer() {
    listener.onPaymentOverdue(
        new PaymentOverdueEvent(
            OCCURRENCE_ID,
            REQUEST_ID,
            2,
            null,
            CUSTOMER_ID,
            UUID.randomUUID(),
            DUE_AT,
            java.math.BigDecimal.TEN,
            12,
            null,
            PaymentOverdueEvent.AdvanceStatus.NONE,
            null,
            null,
            Set.of("CUSTOMER"),
            5,
            12));
    verify(notifications)
        .saveAndFlush(
            argThat(
                n ->
                    CUSTOMER_ID.equals(n.getRecipientUserId())
                        && n.getBody().contains("New requests are paused")));
    verifyNoInteractions(userAccess);
  }

  @Test
  void customEarlyReminderCanBeManagerOnly() {
    var manager = UUID.randomUUID();
    when(userAccess.findActiveUser(manager))
        .thenReturn(java.util.Optional.of(new UserAccess.ActiveUser(manager, Set.of("MANAGER"))));
    listener.onPaymentReminder(
        new PaymentReminderEvent(
            OCCURRENCE_ID,
            REQUEST_ID,
            2,
            INSPECTION_ID,
            CUSTOMER_ID,
            DUE_AT,
            java.math.BigDecimal.TEN,
            6,
            manager,
            Set.of("MANAGER")));
    verify(notifications)
        .saveAndFlush(
            argThat(
                n ->
                    manager.equals(n.getRecipientUserId())
                        && n.getTargetPath().startsWith("/manager/")));
  }
}
