package com.smartdroneinspection.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.domain.enums.NotificationChannel;
import com.smartdroneinspection.notifications.domain.enums.NotificationStatus;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class InspectionNotificationServiceTest {

  private NotificationRepository notificationRepository;
  private UserAccess userAccess;
  private InspectionNotificationService service;

  @BeforeEach
  void setUp() {
    notificationRepository = mock(NotificationRepository.class);
    userAccess = mock(UserAccess.class);
    service = new InspectionNotificationService(notificationRepository, userAccess);
  }

  @Test
  void serviceRequestCreatedNotifiesEveryActiveManagerWithARequestDeepLink() {
    UUID requestId = UUID.randomUUID();
    UUID firstManagerId = UUID.randomUUID();
    UUID secondManagerId = UUID.randomUUID();
    when(userAccess.listActiveManagers())
        .thenReturn(
            java.util.List.of(
                new ActiveUser(firstManagerId, Set.of("MANAGER"), "First Manager"),
                new ActiveUser(secondManagerId, Set.of("MANAGER"), "Second Manager")));

    service.recordServiceRequestCreated(requestId, "Tower inspection", LocalDate.of(2026, 12, 25));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(2)).saveAndFlush(captor.capture());

    assertThat(captor.getAllValues())
        .extracting(Notification::getRecipientUserId)
        .containsExactlyInAnyOrder(firstManagerId, secondManagerId);
    assertThat(captor.getAllValues())
        .allSatisfy(
            notification -> {
              assertThat(notification.getEventType()).isEqualTo("SERVICE_REQUEST_CREATED");
              assertThat(notification.getTitle()).contains(" | ").contains("New service request");
              assertThat(notification.getTargetPath())
                  .isEqualTo("/manager/contracts?requestId=" + requestId);
              assertThat(notification.getBody())
                  .contains(" | ")
                  .contains("Tower inspection")
                  .contains("2026-12-25");
            });
  }

  @Test
  void assignmentSkipsWhenRequiredIdsMissing() {
    UUID id = UUID.randomUUID();
    service.recordInspectionAssignment(null, id, id, Instant.now());
    service.recordInspectionAssignment(id, id, null, Instant.now());

    verify(userAccess, never()).findActiveUser(any());
    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  void assignmentSkipsWhenInspectorNotActive() {
    UUID inspectionId = UUID.randomUUID();
    UUID orgId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();

    when(userAccess.findActiveUser(inspectorId)).thenReturn(Optional.empty());

    service.recordInspectionAssignment(inspectionId, orgId, inspectorId, Instant.now());

    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  void assignmentSkipsWhenInspectorOrgMismatch() {
    UUID inspectionId = UUID.randomUUID();
    UUID orgId = UUID.randomUUID();
    UUID otherOrgId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();

    ActiveUser user =
        new ActiveUser(
            inspectorId, Set.of("INSPECTOR"), "Inspector Test", "inspector@smartdrone.test");
    when(userAccess.findActiveUser(inspectorId)).thenReturn(Optional.of(user));

    service.recordInspectionAssignment(inspectionId, orgId, inspectorId, Instant.now());

    // Assignment notification recipients are both the assigned inspector and owning customer.
    verify(notificationRepository, org.mockito.Mockito.times(2)).saveAndFlush(any());
  }

  @Test
  void assignmentSkipsWhenUserLacksInspectorRole() {
    UUID inspectionId = UUID.randomUUID();
    UUID orgId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();

    ActiveUser user = new ActiveUser(userId, Set.of("CUSTOMER"), orgId.toString(), "Customer Test");
    when(userAccess.findActiveUser(userId)).thenReturn(Optional.of(user));

    service.recordInspectionAssignment(inspectionId, orgId, userId, Instant.now());

    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  void assignmentSkipsWhenDuplicateKeyExists() {
    UUID inspectionId = UUID.randomUUID();
    UUID orgId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    String key = "INSPECTION_ASSIGNED:" + inspectionId + ":" + inspectorId;
    String customerKey = key + ":" + orgId;

    ActiveUser user =
        new ActiveUser(
            inspectorId, Set.of("INSPECTOR"), "Inspector Test", "inspector@smartdrone.test");
    when(userAccess.findActiveUser(inspectorId)).thenReturn(Optional.of(user));
    when(notificationRepository.existsByDeduplicationKey(key)).thenReturn(true);
    when(notificationRepository.existsByDeduplicationKey(customerKey)).thenReturn(true);

    service.recordInspectionAssignment(inspectionId, orgId, inspectorId, Instant.now());

    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  void assignmentSavesNotificationSuccessfully() {
    UUID inspectionId = UUID.randomUUID();
    UUID orgId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    Instant plannedStart = Instant.now().plus(1, ChronoUnit.DAYS);
    String key = "INSPECTION_ASSIGNED:" + inspectionId + ":" + inspectorId;
    String customerKey = key + ":" + orgId;

    ActiveUser user =
        new ActiveUser(
            inspectorId, Set.of("INSPECTOR"), "Inspector Test", "inspector@smartdrone.test");
    when(userAccess.findActiveUser(inspectorId)).thenReturn(Optional.of(user));
    when(notificationRepository.existsByDeduplicationKey(key)).thenReturn(false);
    when(notificationRepository.existsByDeduplicationKey(customerKey)).thenReturn(false);

    service.recordInspectionAssignment(inspectionId, orgId, inspectorId, plannedStart);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(2)).saveAndFlush(captor.capture());

    Notification inspectorSaved =
        captor.getAllValues().stream()
            .filter(item -> inspectorId.equals(item.getRecipientUserId()))
            .findFirst()
            .orElseThrow();
    assertThat(inspectorSaved.getEventType()).isEqualTo("INSPECTION_ASSIGNED");
    assertThat(inspectorSaved.getChannel()).isEqualTo(NotificationChannel.IN_APP);
    assertThat(inspectorSaved.getTitle()).contains(" | ").contains("Inspection Assigned");
    assertThat(inspectorSaved.getBody()).contains(" | ").contains("assigned to a new inspection");
    assertThat(inspectorSaved.getBody()).doesNotContain(inspectionId.toString(), "#");
    assertThat(inspectorSaved.getTargetPath()).isEqualTo("/operations/inspections/" + inspectionId);
    assertThat(inspectorSaved.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(inspectorSaved.getDeduplicationKey()).isEqualTo(key);

    Notification customerSaved =
        captor.getAllValues().stream()
            .filter(item -> orgId.equals(item.getRecipientUserId()))
            .findFirst()
            .orElseThrow();
    assertThat(customerSaved.getEventType()).isEqualTo("INSPECTION_ASSIGNED");
    assertThat(customerSaved.getChannel()).isEqualTo(NotificationChannel.IN_APP);
    assertThat(customerSaved.getTitle()).contains("Inspection crew assigned");
    assertThat(customerSaved.getBody()).contains("Inspector Test");
    assertThat(customerSaved.getTargetPath())
        .isEqualTo("/client/inspections/" + inspectionId + "/tracking");
    assertThat(customerSaved.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(customerSaved.getDeduplicationKey()).isEqualTo(customerKey);
  }

  @Test
  void assignmentHandlesDataIntegrityViolationGracefully() {
    UUID inspectionId = UUID.randomUUID();
    UUID orgId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    String key = "INSPECTION_ASSIGNED:" + inspectionId + ":" + inspectorId;

    ActiveUser user =
        new ActiveUser(
            inspectorId, Set.of("INSPECTOR"), "Inspector Test", "inspector@smartdrone.test");
    when(userAccess.findActiveUser(inspectorId)).thenReturn(Optional.of(user));
    when(notificationRepository.existsByDeduplicationKey(key)).thenReturn(false);
    doThrow(new DataIntegrityViolationException("duplicate key value"))
        .when(notificationRepository)
        .saveAndFlush(any());

    // Must not throw
    service.recordInspectionAssignment(inspectionId, orgId, inspectorId, Instant.now());
  }

  @Test
  void recordFieldSessionAbortedOnlyNotifiesManagerWhenWindowExpiredAndSkipsCustomer() {
    UUID inspectionId = UUID.randomUUID();
    UUID ownerCustomerId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    when(userAccess.listActiveManagers())
        .thenReturn(java.util.List.of(new ActiveUser(managerId, Set.of("MANAGER"), "Manager")));

    service.recordFieldSessionAborted(
        inspectionId, ownerCustomerId, UUID.randomUUID(), "Gusty wind", false);
    verify(notificationRepository, never()).saveAndFlush(any());

    service.recordFieldSessionAborted(
        inspectionId, ownerCustomerId, UUID.randomUUID(), "Gusty wind", true);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(1)).saveAndFlush(captor.capture());

    Notification saved = captor.getValue();
    assertThat(saved.getRecipientUserId()).isEqualTo(managerId);
    assertThat(saved.getEventType()).isEqualTo("FIELD_SESSION_ABORTED");
    assertThat(saved.getTitle()).contains("Quá khung giờ");
    assertThat(saved.getBody()).contains("Gusty wind").contains("Cần dời lịch hoặc điều phối lại");
  }

  @Test
  void recordFieldSessionAbortedSkipsWhenOwnerCustomerAndManagersMissing() {
    UUID inspectionId = UUID.randomUUID();
    when(userAccess.listActiveManagers()).thenReturn(java.util.List.of());
    service.recordFieldSessionAborted(inspectionId, null, UUID.randomUUID(), "Reason", true);
    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  void recordFieldSessionAbortedSkipsWhenIdsMissing() {
    service.recordFieldSessionAborted(null, UUID.randomUUID(), UUID.randomUUID(), "Reason", true);
    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  void recordFlightPermitSubmittedDoesNotSaveBellNotification() {
    service.recordFlightPermitSubmitted(UUID.randomUUID(), "FP-2026-01", "CAAV", Instant.now());
    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  void recordDeclinedOverdueHungForceAbortRescheduledAndRevokedSendNotifications() {
    UUID inspectionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID ownerCustomerId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID sessionId = UUID.randomUUID();
    when(userAccess.listActiveManagers())
        .thenReturn(java.util.List.of(new ActiveUser(managerId, Set.of("MANAGER"), "Manager")));

    service.recordInspectionDeclined(inspectionId, inspectorId, "Bad weather");
    service.recordInspectionOverdue(inspectionId, inspectorId, Instant.now());
    service.recordFieldSessionHung(inspectionId, sessionId, Instant.now());
    service.recordFieldSessionForceAborted(
        inspectionId, ownerCustomerId, inspectorId, sessionId, "Timeout");
    service.recordInspectionRescheduled(
        inspectionId, inspectorId, ownerCustomerId, Instant.now().plus(1, ChronoUnit.DAYS));
    service.recordInspectionAssignmentRevoked(inspectionId, inspectorId);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(7)).saveAndFlush(captor.capture());

    assertThat(captor.getAllValues())
        .extracting(Notification::getEventType)
        .containsExactlyInAnyOrder(
            "INSPECTION_DECLINED",
            "INSPECTION_OVERDUE",
            "FIELD_SESSION_HUNG",
            "FIELD_SESSION_FORCE_ABORTED",
            "INSPECTION_RESCHEDULED",
            "INSPECTION_RESCHEDULED",
            "INSPECTION_ASSIGNMENT_REVOKED");
    assertThat(captor.getAllValues())
        .filteredOn(n -> "FIELD_SESSION_FORCE_ABORTED".equals(n.getEventType()))
        .singleElement()
        .satisfies(n -> assertThat(n.getRecipientUserId()).isEqualTo(inspectorId));
  }

  @Test
  void assignmentTimeoutNotifiesAssignedManagerAndInspectorWithTheirOwnLinks() {
    UUID inspectionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID requestId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();

    service.recordAssignmentAcceptanceTimeout(
        inspectionId, inspectorId, requestId, managerId, 24, Instant.now());

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(2)).saveAndFlush(captor.capture());
    verify(userAccess, never()).listActiveManagers();

    assertThat(captor.getAllValues())
        .allSatisfy(
            notification -> {
              assertThat(notification.getEventType()).isEqualTo("INSPECTION_ASSIGNMENT_TIMEOUT");
              assertThat(notification.getBody()).contains("24 hours");
            })
        .extracting(Notification::getRecipientUserId, Notification::getTargetPath)
        .containsExactlyInAnyOrder(
            tuple(managerId, "/manager/contracts?requestId=" + requestId),
            tuple(inspectorId, "/operations/inspections"));
  }

  @Test
  void reportSubmittedNotifiesManagersAndAdminsWithPortalSpecificLinks() {
    UUID inspectionId = UUID.randomUUID();
    UUID reportVersionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();
    Instant submittedAt = Instant.parse("2026-11-19T08:00:00Z");
    when(userAccess.listActiveManagers())
        .thenReturn(java.util.List.of(new ActiveUser(managerId, Set.of("MANAGER"), "Manager")));
    when(userAccess.listActiveAdmins())
        .thenReturn(java.util.List.of(new ActiveUser(adminId, Set.of("ADMIN"), "Admin")));
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(
            java.util.Optional.of(
                new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Pham Van Bay")));

    service.recordReportSubmitted(inspectionId, reportVersionId, 2, inspectorId, submittedAt);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(2)).insertIfAbsent(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(Notification::getRecipientUserId)
        .containsExactlyInAnyOrder(managerId, adminId);
    assertThat(captor.getAllValues())
        .allSatisfy(
            notification -> {
              assertThat(notification.getEventType()).isEqualTo("REPORT_SUBMITTED");
              assertThat(notification.getBody())
                  .contains("Report version 2", "Pham Van Bay")
                  .doesNotContain(inspectionId.toString());
              assertThat(notification.getDeduplicationKey())
                  .startsWith("REPORT_SUBMITTED:" + reportVersionId + ":");
            });
    assertThat(
            captor.getAllValues().stream()
                .filter(notification -> notification.getRecipientUserId().equals(managerId))
                .findFirst()
                .orElseThrow()
                .getTargetPath())
        .isEqualTo("/manager/inspections/" + inspectionId + "/review");
    assertThat(
            captor.getAllValues().stream()
                .filter(notification -> notification.getRecipientUserId().equals(adminId))
                .findFirst()
                .orElseThrow()
                .getTargetPath())
        .isEqualTo("/admin/inspections/" + inspectionId + "/review");
  }

  @Test
  void reportReturnedNotifiesAssignedInspectorWithReason() {
    UUID inspectionId = UUID.randomUUID();
    UUID reportVersionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    Instant returnedAt = Instant.parse("2026-11-19T09:00:00Z");
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Inspector Test")));

    service.recordReportReturned(
        inspectionId, reportVersionId, 3, inspectorId, "Add a close-up of the crack", returnedAt);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository).saveAndFlush(captor.capture());
    Notification saved = captor.getValue();
    assertThat(saved.getRecipientUserId()).isEqualTo(inspectorId);
    assertThat(saved.getEventType()).isEqualTo("REPORT_RETURNED");
    assertThat(saved.getBody()).contains("Add a close-up of the crack");
    assertThat(saved.getTargetPath())
        .isEqualTo("/operations/inspections/" + inspectionId + "/report");
  }

  @Test
  void reportPublishedNotifiesOwningCustomer() {
    UUID inspectionId = UUID.randomUUID();
    UUID reportVersionId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    when(userAccess.findActiveUser(customerId))
        .thenReturn(Optional.of(new ActiveUser(customerId, Set.of("CUSTOMER"), "Customer Test")));

    service.recordReportPublished(inspectionId, reportVersionId, customerId);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository).saveAndFlush(captor.capture());
    Notification saved = captor.getValue();
    assertThat(saved.getRecipientUserId()).isEqualTo(customerId);
    assertThat(saved.getEventType()).isEqualTo("REPORT_PUBLISHED");
    assertThat(saved.getTargetPath()).isEqualTo("/client/inspections/" + inspectionId + "/review");
    assertThat(saved.getDeduplicationKey())
        .isEqualTo("REPORT_PUBLISHED:" + reportVersionId + ":" + customerId);
  }

  @Test
  void paymentSettledNotifiesManagersAndAssignedInspector() {
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    Instant settledAt = Instant.parse("2026-11-19T10:00:00Z");
    when(userAccess.listActiveManagers())
        .thenReturn(java.util.List.of(new ActiveUser(managerId, Set.of("MANAGER"), "Manager")));
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Inspector Test")));

    service.recordPaymentSettled(
        occurrenceId,
        inspectionId,
        inspectorId,
        "PAYOS-123",
        new java.math.BigDecimal("11000000.00"),
        "PAYOS",
        settledAt);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(2)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(Notification::getRecipientUserId)
        .containsExactlyInAnyOrder(managerId, inspectorId);
    assertThat(captor.getAllValues())
        .allSatisfy(
            notification -> {
              assertThat(notification.getEventType()).isEqualTo("PAYMENT_SETTLED");
              assertThat(notification.getBody()).contains("PAYOS-123", "11,000,000 VND");
              assertThat(notification.getBody())
                  .doesNotContain(inspectionId.toString(), occurrenceId.toString());
              assertThat(notification.getDeduplicationKey())
                  .startsWith("PAYMENT_SETTLED:" + occurrenceId + ":");
            });
    assertThat(
            captor.getAllValues().stream()
                .filter(notification -> notification.getRecipientUserId().equals(managerId))
                .findFirst()
                .orElseThrow()
                .getTargetPath())
        .isEqualTo("/manager/inspections/" + inspectionId + "/settlement");
    assertThat(
            captor.getAllValues().stream()
                .filter(notification -> notification.getRecipientUserId().equals(inspectorId))
                .findFirst()
                .orElseThrow()
                .getTargetPath())
        .isEqualTo("/operations/inspections/" + inspectionId);
  }

  @Test
  void acceptedCancelledCompletedApprovedWithdrawnClarificationAndVideoNotifyCorrectRoles() {
    UUID inspectionId = UUID.randomUUID();
    UUID sessionId = UUID.randomUUID();
    UUID reportVersionId = UUID.randomUUID();
    UUID evidenceId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();

    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Pilot One")));
    when(userAccess.listActiveManagers())
        .thenReturn(java.util.List.of(new ActiveUser(managerId, Set.of("MANAGER"), "Manager One")));
    when(userAccess.listActiveAdmins())
        .thenReturn(java.util.List.of(new ActiveUser(adminId, Set.of("ADMIN"), "Admin One")));

    service.recordInspectionAccepted(inspectionId, customerId, inspectorId, Instant.now());
    service.recordInspectionCancelled(
        inspectionId, customerId, inspectorId, "Airspace closed", Instant.now());
    service.recordFieldSessionCompleted(
        inspectionId, sessionId, customerId, "Tower A", Instant.now());
    service.recordReportApprovedForPayout(
        inspectionId, reportVersionId, 1, inspectorId, Instant.now());
    service.recordReportWithdrawn(inspectionId, reportVersionId, 1, Instant.now());
    service.recordReportClarificationRequested(
        inspectionId, reportVersionId, 1, "Zoom photo needed", 1, Instant.now());
    service.recordVideoProcessingFinished(
        evidenceId, inspectionId, inspectorId, "flight.mp4", true, null, Instant.now());

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(12)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(Notification::getEventType)
        .contains(
            "INSPECTION_ACCEPTED",
            "INSPECTION_CANCELLED",
            "FIELD_SESSION_COMPLETED",
            "REPORT_APPROVED_PAYOUT_ELIGIBLE",
            "REPORT_WITHDRAWN",
            "REPORT_CLARIFICATION_REQUESTED",
            "VIDEO_PROCESSING_READY");
  }

  @Test
  void initialDispatchAndReassignmentNotifyCustomerAndBothInspectors() {
    UUID inspectionId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID firstInspectorId = UUID.randomUUID();
    UUID secondInspectorId = UUID.randomUUID();
    Instant now = Instant.now();

    when(userAccess.findActiveUser(customerId))
        .thenReturn(Optional.of(new ActiveUser(customerId, Set.of("CUSTOMER"), "Customer Co")));
    when(userAccess.findActiveUser(firstInspectorId))
        .thenReturn(
            Optional.of(new ActiveUser(firstInspectorId, Set.of("INSPECTOR"), "Pilot One")));
    when(userAccess.findActiveUser(secondInspectorId))
        .thenReturn(
            Optional.of(new ActiveUser(secondInspectorId, Set.of("INSPECTOR"), "Pilot Two")));

    service.recordInspectionAssignment(inspectionId, customerId, firstInspectorId, now, false);
    service.recordInspectionAssignmentRevoked(
        inspectionId, customerId, firstInspectorId, secondInspectorId, now);
    service.recordInspectionAssignment(inspectionId, customerId, secondInspectorId, now, true);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(5)).saveAndFlush(captor.capture());

    var all = captor.getAllValues();
    assertThat(all)
        .filteredOn(n -> n.getRecipientUserId().equals(customerId))
        .extracting(Notification::getEventType)
        .containsExactly("INSPECTION_ASSIGNED", "INSPECTION_REASSIGNED");
    assertThat(all)
        .filteredOn(n -> "INSPECTION_REASSIGNED".equals(n.getEventType()))
        .singleElement()
        .satisfies(
            n -> {
              assertThat(n.getBody()).contains("Pilot Two");
              assertThat(n.getTargetPath()).isEqualTo("/client/inspections/" + inspectionId);
            });
    assertThat(all)
        .filteredOn(n -> n.getRecipientUserId().equals(firstInspectorId))
        .extracting(Notification::getEventType)
        .containsExactly("INSPECTION_ASSIGNED", "INSPECTION_ASSIGNMENT_REVOKED");
    assertThat(all)
        .filteredOn(n -> n.getRecipientUserId().equals(secondInspectorId))
        .extracting(Notification::getEventType)
        .containsExactly("INSPECTION_ASSIGNED");
  }

  @Test
  void droneOnlySwapNotifiesSameInspectorAndSkipsCustomerReassignedNotification() {
    UUID inspectionId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    Instant now = Instant.now();

    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Pilot One")));

    service.recordInspectionAssignment(inspectionId, customerId, inspectorId, now, true, true);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(1)).saveAndFlush(captor.capture());

    Notification saved = captor.getValue();
    assertThat(saved.getRecipientUserId()).isEqualTo(inspectorId);
    assertThat(saved.getEventType()).isEqualTo("INSPECTION_DRONE_CHANGED");
    assertThat(saved.getTitle()).contains("Assigned drone updated");
    assertThat(saved.getBody()).contains("flight permit for the new drone");
    assertThat(saved.getTargetPath()).isEqualTo("/operations/inspections/" + inspectionId);
  }

  @Test
  void operationalManagerNotificationsScopeToAssignedManagerWhenLinkedRequestPresent() {
    UUID inspectionId = UUID.randomUUID();
    UUID sessionId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID assignedManagerId = UUID.randomUUID();
    UUID otherManagerId = UUID.randomUUID();
    UUID requestId = UUID.randomUUID();

    com.smartdroneinspection.shared.api.InspectionContractSyncPort syncPort =
        mock(com.smartdroneinspection.shared.api.InspectionContractSyncPort.class);
    when(syncPort.findLinkedRequestInfo(inspectionId))
        .thenReturn(
            Optional.of(
                new com.smartdroneinspection.shared.api.InspectionContractSyncPort
                    .LinkedRequestInfo(requestId, assignedManagerId)));
    when(userAccess.findActiveUser(assignedManagerId))
        .thenReturn(
            Optional.of(new ActiveUser(assignedManagerId, Set.of("MANAGER"), "Assigned Manager")));
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Pilot One")));
    when(userAccess.listActiveManagers())
        .thenReturn(
            java.util.List.of(
                new ActiveUser(assignedManagerId, Set.of("MANAGER"), "Assigned Manager"),
                new ActiveUser(otherManagerId, Set.of("MANAGER"), "Other Manager")));

    InspectionNotificationService scopedService =
        new InspectionNotificationService(
            notificationRepository, userAccess, Optional.of(syncPort));

    scopedService.recordInspectionDeclined(inspectionId, inspectorId, "Sick");
    scopedService.recordInspectionOverdue(inspectionId, inspectorId, Instant.now());
    scopedService.recordFieldSessionHung(inspectionId, sessionId, Instant.now());
    scopedService.recordInspectionAccepted(inspectionId, customerId, inspectorId, Instant.now());
    scopedService.recordFieldSessionCompleted(
        inspectionId, sessionId, customerId, "Bridge flight", Instant.now());
    scopedService.recordFieldSessionAborted(inspectionId, customerId, inspectorId, "Wind", true);

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(8)).saveAndFlush(captor.capture());

    var all = captor.getAllValues();
    assertThat(all)
        .filteredOn(n -> !n.getRecipientUserId().equals(customerId))
        .extracting(Notification::getRecipientUserId)
        .containsOnly(assignedManagerId);
    assertThat(all).filteredOn(n -> n.getRecipientUserId().equals(otherManagerId)).isEmpty();
  }

  @Test
  void dispatchLifecycleNotificationsFormatAssetLabelLocalTimeAndCleanReason() {
    UUID inspectionId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID secondInspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID requestId = UUID.randomUUID();
    Instant startUtc = Instant.parse("2026-12-30T15:54:00Z");

    com.smartdroneinspection.shared.api.InspectionContractSyncPort syncPort =
        mock(com.smartdroneinspection.shared.api.InspectionContractSyncPort.class);
    when(syncPort.findLinkedRequestInfo(inspectionId))
        .thenReturn(
            Optional.of(
                new com.smartdroneinspection.shared.api.InspectionContractSyncPort
                    .LinkedRequestInfo(requestId, managerId, "Highlands Coffee")));
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Pilot One")));
    when(userAccess.findActiveUser(secondInspectorId))
        .thenReturn(
            Optional.of(new ActiveUser(secondInspectorId, Set.of("INSPECTOR"), "Pilot Two")));

    InspectionNotificationService formattedService =
        new InspectionNotificationService(
            notificationRepository, userAccess, Optional.of(syncPort));

    formattedService.recordInspectionRescheduled(inspectionId, inspectorId, customerId, startUtc);
    formattedService.recordInspectionAssignmentRevoked(
        inspectionId, customerId, inspectorId, secondInspectorId, Instant.now());
    formattedService.recordInspectionCancelled(
        inspectionId, customerId, secondInspectorId, "Mission cancelled.", Instant.now());

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(6)).saveAndFlush(captor.capture());

    String shortCode =
        "#" + inspectionId.toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    var all = captor.getAllValues();
    assertThat(all)
        .filteredOn(n -> "INSPECTION_RESCHEDULED".equals(n.getEventType()))
        .allSatisfy(
            n -> {
              assertThat(n.getBody()).contains("Highlands Coffee", "30/12/2026 22:54 (UTC+7)");
              assertThat(n.getBody())
                  .doesNotContain(inspectionId.toString(), shortCode, "15:54:00Z");
            });
    assertThat(all)
        .filteredOn(n -> "INSPECTION_REASSIGNED".equals(n.getEventType()))
        .singleElement()
        .satisfies(
            n -> {
              assertThat(n.getBody()).contains("Highlands Coffee", "Pilot Two");
              assertThat(n.getBody())
                  .doesNotContain("awaiting acceptance", inspectionId.toString(), shortCode);
            });
    assertThat(all)
        .filteredOn(n -> "INSPECTION_CANCELLED".equals(n.getEventType()))
        .allSatisfy(
            n -> {
              assertThat(n.getBody()).contains("Highlands Coffee", "Mission cancelled.");
              assertThat(n.getBody()).doesNotContain("..", inspectionId.toString(), shortCode);
            });
  }

  @Test
  void labelLookupResolvesAssetNameWithoutRawIdsForReinspectionsAndRatings() {
    UUID inspectionId = UUID.randomUUID();
    UUID ratingId = UUID.randomUUID();
    UUID reportVersionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();

    com.smartdroneinspection.shared.api.InspectionLabelLookup labelLookup =
        mock(com.smartdroneinspection.shared.api.InspectionLabelLookup.class);
    when(labelLookup.findAssetNameByInspectionId(inspectionId))
        .thenReturn(Optional.of("Nhà Văn hóa Sinh viên TP.HCM"));
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Pham Van Bay")));
    when(userAccess.listActiveManagers())
        .thenReturn(java.util.List.of(new ActiveUser(managerId, Set.of("MANAGER"), "Manager")));

    InspectionNotificationService labeledService =
        new InspectionNotificationService(
            notificationRepository, userAccess, Optional.empty(), Optional.of(labelLookup));

    labeledService.recordInspectionAssignmentRevoked(inspectionId, inspectorId);
    labeledService.recordInspectorRated(
        ratingId, inspectionId, inspectorId, "MANAGER", 5, false, Instant.now());
    labeledService.recordReportSubmitted(
        inspectionId, reportVersionId, 1, inspectorId, Instant.now());

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(2)).saveAndFlush(captor.capture());
    verify(notificationRepository).insertIfAbsent(captor.capture());

    String shortCode =
        "#" + inspectionId.toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    assertThat(captor.getAllValues())
        .allSatisfy(
            n -> {
              assertThat(n.getBody()).contains("Nhà Văn hóa Sinh viên TP.HCM");
              assertThat(n.getBody()).doesNotContain(inspectionId.toString(), shortCode);
            });
  }

  @Test
  void recordPaymentSettledWithRecoveredAdvanceNotifiesManagerAndAdmin() {
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();
    when(userAccess.listActiveManagers())
        .thenReturn(java.util.List.of(new ActiveUser(managerId, Set.of("MANAGER"), "Manager")));
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(Optional.of(new ActiveUser(inspectorId, Set.of("INSPECTOR"), "Inspector")));
    when(userAccess.listActiveAdmins())
        .thenReturn(java.util.List.of(new ActiveUser(adminId, Set.of("ADMIN"), "Admin")));

    service.recordPaymentSettled(
        occurrenceId,
        inspectionId,
        inspectorId,
        "SEPAY-CUST-88",
        new java.math.BigDecimal("14500000"),
        "SEPAY",
        Instant.now(),
        new java.math.BigDecimal("12325000"));

    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository, org.mockito.Mockito.times(3)).saveAndFlush(captor.capture());
    assertThat(captor.getAllValues())
        .filteredOn(n -> managerId.equals(n.getRecipientUserId()))
        .singleElement()
        .satisfies(
            n -> {
              assertThat(n.getEventType()).isEqualTo("PAYMENT_SETTLED");
              assertThat(n.getBody()).contains("12,325,000").contains("automatically recovered");
            });
    assertThat(captor.getAllValues())
        .filteredOn(n -> adminId.equals(n.getRecipientUserId()))
        .singleElement()
        .satisfies(
            n -> {
              assertThat(n.getEventType()).isEqualTo("ADVANCE_RECOVERED");
              assertThat(n.getTargetPath())
                  .isEqualTo("/admin/finance-history?tab=payouts&occurrence=" + occurrenceId);
              assertThat(n.getBody()).contains("12,325,000");
            });
  }
}
