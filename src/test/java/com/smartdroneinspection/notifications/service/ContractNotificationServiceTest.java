package com.smartdroneinspection.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.contracts.events.ContractDepositSettledEvent;
import com.smartdroneinspection.contracts.events.CustomerReportAcceptedEvent;
import com.smartdroneinspection.contracts.events.InspectorPayoutSettledEvent;
import com.smartdroneinspection.contracts.events.InspectorReceivableRecoveryEvent;
import com.smartdroneinspection.contracts.events.OccurrenceRefundEvent;
import com.smartdroneinspection.contracts.events.ServiceQuoteAcceptedEvent;
import com.smartdroneinspection.contracts.events.ServiceQuoteSavedEvent;
import com.smartdroneinspection.contracts.events.ServiceRequestManagerChangedEvent;
import com.smartdroneinspection.contracts.events.SignedContractUploadedEvent;
import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ContractNotificationServiceTest {

  private NotificationRepository notificationRepository;
  private UserAccess userAccess;
  private ContractNotificationService service;

  @BeforeEach
  void setUp() {
    notificationRepository = mock(NotificationRepository.class);
    userAccess = mock(UserAccess.class);
    service = new ContractNotificationService(notificationRepository, userAccess);
  }

  @Test
  void managerChangedNotifiesNewAndPreviousManager() {
    UUID requestId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID prevMgr = UUID.randomUUID();
    UUID newMgr = UUID.randomUUID();

    service.recordManagerChanged(
        new ServiceRequestManagerChangedEvent(
            requestId, customerId, prevMgr, newMgr, "REASSIGNED", "Bridge survey", Instant.now()));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(2)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(Notification::getRecipientUserId, Notification::getEventType)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple(newMgr, "SERVICE_REQUEST_ASSIGNED"),
            org.assertj.core.groups.Tuple.tuple(prevMgr, "SERVICE_REQUEST_UNASSIGNED"));
  }

  @Test
  void quoteSavedAcceptedAndContractUploadedSendBilingualNotifications() {
    UUID requestId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    when(userAccess.findActiveUser(managerId))
        .thenReturn(Optional.of(new ActiveUser(managerId, Set.of("MANAGER"), "Mgr")));

    service.recordQuoteSaved(
        new ServiceQuoteSavedEvent(
            requestId,
            customerId,
            "Roof scan",
            false,
            new BigDecimal("5000000"),
            "VND",
            Instant.now()));
    service.recordQuoteAccepted(
        new ServiceQuoteAcceptedEvent(
            requestId, customerId, managerId, "Roof scan", Instant.now()));
    service.recordSignedContractUploaded(
        new SignedContractUploadedEvent(requestId, customerId, "Roof scan", Instant.now()));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(3)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(Notification::getEventType)
        .containsExactly("QUOTE_ISSUED", "QUOTE_ACCEPTED", "SIGNED_CONTRACT_UPLOADED");
    assertThat(captor.getAllValues()).allSatisfy(n -> assertThat(n.getTitle()).contains(" | "));
  }

  @Test
  void customerReportAcceptedPayoutSettledRefundAndRecoveryNotifyRecipients() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID refundId = UUID.randomUUID();
    UUID receivableId = UUID.randomUUID();

    when(userAccess.findActiveUser(managerId))
        .thenReturn(Optional.of(new ActiveUser(managerId, Set.of("MANAGER"), "Mgr")));

    service.recordCustomerReportAccepted(
        new CustomerReportAcceptedEvent(
            requestId,
            occurrenceId,
            inspectionId,
            customerId,
            managerId,
            Instant.now().plusSeconds(86400),
            Instant.now()));
    service.recordInspectorPayoutSettled(
        new InspectorPayoutSettledEvent(
            occurrenceId,
            requestId,
            inspectionId,
            inspectorId,
            managerId,
            "PAY-01",
            new BigDecimal("3500000"),
            "SEPAY",
            true,
            Instant.now()));
    service.recordOccurrenceRefund(
        new OccurrenceRefundEvent(
            refundId,
            occurrenceId,
            requestId,
            inspectionId,
            customerId,
            inspectorId,
            managerId,
            "INITIATED",
            new BigDecimal("1000000"),
            "REF-1",
            "Weather",
            Instant.now()));
    service.recordInspectorReceivableRecovery(
        new InspectorReceivableRecoveryEvent(
            receivableId,
            occurrenceId,
            requestId,
            inspectorId,
            new BigDecimal("200000"),
            "REC-1",
            Instant.now()));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(7)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .filteredOn(n -> "REFUND_INITIATED".equals(n.getEventType()))
        .extracting(Notification::getRecipientUserId)
        .containsExactlyInAnyOrder(customerId, managerId, inspectorId);
    assertThat(captor.getAllValues())
        .extracting(Notification::getEventType)
        .containsExactlyInAnyOrder(
            "REPORT_ACCEPTED_BY_CUSTOMER",
            "PAYOUT_SETTLED",
            "PAYOUT_SETTLED",
            "REFUND_INITIATED",
            "REFUND_INITIATED",
            "REFUND_INITIATED",
            "RECEIVABLE_RECOVERY_RECORDED");
  }

  @Test
  void contractDepositSettledNotifiesCustomerManagerAndAdmin() {
    UUID requestId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();
    when(userAccess.findActiveUser(managerId))
        .thenReturn(Optional.of(new ActiveUser(managerId, Set.of("MANAGER"), "Mgr")));
    when(userAccess.listActiveAdmins())
        .thenReturn(java.util.List.of(new ActiveUser(adminId, Set.of("ADMIN"), "Admin")));

    service.recordContractDepositSettled(
        new ContractDepositSettledEvent(
            requestId,
            customerId,
            managerId,
            "3-flight bridge inspection",
            new BigDecimal("9000000"),
            new BigDecimal("30.00"),
            "SEPAY",
            "FT-2026-01",
            Instant.now()));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(3)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(Notification::getRecipientUserId, Notification::getEventType)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple(customerId, "CONTRACT_DEPOSIT_SETTLED"),
            org.assertj.core.groups.Tuple.tuple(managerId, "CONTRACT_DEPOSIT_SETTLED"),
            org.assertj.core.groups.Tuple.tuple(adminId, "CONTRACT_DEPOSIT_SETTLED"));
  }

  @Test
  void serviceRequestCancelledNotifiesOwningCustomer() {
    UUID requestId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    Instant now = Instant.now();

    service.recordServiceRequestCancelled(
        new com.smartdroneinspection.contracts.events.ServiceRequestCancelledEvent(
            requestId, customerId, "Roof thermal survey", "Weather window closed", now));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository).saveAndFlush(captor.capture());
    Notification saved = captor.getValue();
    assertThat(saved.getRecipientUserId()).isEqualTo(customerId);
    assertThat(saved.getEventType()).isEqualTo("SERVICE_REQUEST_CANCELLED");
    assertThat(saved.getTargetPath()).isEqualTo("/client/contracts?requestId=" + requestId);
    assertThat(saved.getBody()).contains("Roof thermal survey").contains("Weather window closed");
  }

  @Test
  void partnerHelpRequestedNotifiesAssignedManagerWithUrgencyAndReason() {
    UUID requestId = UUID.randomUUID();
    UUID messageId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID otherManagerId = UUID.randomUUID();
    Instant now = Instant.now();

    when(userAccess.findActiveUser(managerId))
        .thenReturn(Optional.of(new ActiveUser(managerId, Set.of("MANAGER"), "Assigned Mgr")));
    when(userAccess.listActiveManagers())
        .thenReturn(
            java.util.List.of(
                new ActiveUser(managerId, Set.of("MANAGER"), "Assigned Mgr"),
                new ActiveUser(otherManagerId, Set.of("MANAGER"), "Other Mgr")));

    service.recordPartnerHelpRequested(
        new com.smartdroneinspection.contracts.events.PartnerHelpRequestedEvent(
            requestId,
            messageId,
            inspectorId,
            "Pham Van Bay",
            managerId,
            "Bridge A",
            "[Need help · URGENT · Drone / equipment issue]\nBattery swollen before takeoff",
            now));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(1)).saveAndFlush(captor.capture());
    Notification saved = captor.getValue();
    assertThat(saved.getRecipientUserId()).isEqualTo(managerId);
    assertThat(saved.getEventType()).isEqualTo("INSPECTOR_NEED_HELP");
    assertThat(saved.getTitle()).contains("Urgent").contains("Khẩn cấp");
    assertThat(saved.getBody())
        .contains("Pham Van Bay")
        .contains("Bridge A")
        .contains("(Sự cố Drone / thiết bị)")
        .contains(" | ")
        .contains("(Drone / equipment issue)")
        .contains("Battery swollen before takeoff");
    assertThat(saved.getTargetPath())
        .isEqualTo(
            "/manager/messages?partnerRequestId=" + requestId + "&inspectorId=" + inspectorId);

    UUID secondMsgId = UUID.randomUUID();
    service.recordPartnerHelpRequested(
        new com.smartdroneinspection.contracts.events.PartnerHelpRequestedEvent(
            requestId,
            secondMsgId,
            inspectorId,
            "Pham Van Bay",
            managerId,
            "Bridge A",
            "[Need help · PRIORITY · Flight permit / airspace] Bridge A (21/12/2026)\nPermit delayed",
            now.plusSeconds(5)));

    ArgumentCaptor<Notification> secondCaptor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(2)).saveAndFlush(secondCaptor.capture());
    Notification second = secondCaptor.getAllValues().get(1);
    assertThat(second.getTitle()).contains("High priority").contains("Ưu tiên cao");
    assertThat(second.getBody())
        .contains("Giấy phép bay / vùng trời")
        .contains("Flight permit / airspace")
        .contains("Permit delayed")
        .doesNotContain("21/12/2026");

    UUID thirdMsgId = UUID.randomUUID();
    service.recordPartnerHelpRequested(
        new com.smartdroneinspection.contracts.events.PartnerHelpRequestedEvent(
            requestId,
            thirdMsgId,
            inspectorId,
            "Pham Van Bay",
            managerId,
            "Bridge A",
            "[Cần hỗ trợ · KHẨN CẤP · Giấy phép bay / vùng trời] Bridge A\nThiếu phép bay",
            now.plusSeconds(10)));

    ArgumentCaptor<Notification> thirdCaptor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(3)).saveAndFlush(thirdCaptor.capture());
    Notification third = thirdCaptor.getAllValues().get(2);
    String[] parts = third.getBody().split(" \\| ", 2);
    assertThat(parts).hasSize(2);
    assertThat(parts[0])
        .contains("Giấy phép bay / vùng trời")
        .doesNotContain("Flight permit / airspace");
    assertThat(parts[1])
        .contains("Flight permit / airspace")
        .doesNotContain("Giấy phép bay / vùng trời");
  }

  @Test
  void advancePayoutNotifiesInspectorManagerAndAdminWithAdvanceType() {
    UUID occurrenceId = UUID.randomUUID();
    UUID requestId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();
    when(userAccess.findActiveUser(managerId))
        .thenReturn(Optional.of(new ActiveUser(managerId, Set.of("MANAGER"), "Mgr")));
    when(userAccess.listActiveAdmins())
        .thenReturn(java.util.List.of(new ActiveUser(adminId, Set.of("ADMIN"), "Admin")));

    service.recordInspectorPayoutSettled(
        new InspectorPayoutSettledEvent(
            occurrenceId,
            requestId,
            inspectionId,
            inspectorId,
            managerId,
            "SEPAY-ADV-01",
            new BigDecimal("12325000"),
            "SEPAY",
            true,
            Instant.now(),
            true));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, times(3)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(Notification::getRecipientUserId, Notification::getEventType)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple(inspectorId, "PAYOUT_ADVANCED"),
            org.assertj.core.groups.Tuple.tuple(managerId, "PAYOUT_ADVANCED"),
            org.assertj.core.groups.Tuple.tuple(adminId, "PAYOUT_ADVANCED"));
    assertThat(captor.getAllValues())
        .filteredOn(n -> inspectorId.equals(n.getRecipientUserId()))
        .singleElement()
        .satisfies(
            n ->
                assertThat(n.getTargetPath())
                    .isEqualTo("/operations/finance-history?occurrence=" + occurrenceId));
    assertThat(captor.getAllValues())
        .filteredOn(n -> adminId.equals(n.getRecipientUserId()))
        .singleElement()
        .satisfies(
            n -> {
              assertThat(n.getTargetPath())
                  .isEqualTo("/admin/finance-history?tab=payouts&occurrence=" + occurrenceId);
              assertThat(n.getBody()).contains("12,325,000").contains("SEPAY-ADV-01");
            });
  }
}
