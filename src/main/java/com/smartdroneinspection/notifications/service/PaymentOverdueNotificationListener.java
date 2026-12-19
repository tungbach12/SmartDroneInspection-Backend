package com.smartdroneinspection.notifications.service;

import com.smartdroneinspection.contracts.events.PaymentOverdueEvent;
import com.smartdroneinspection.contracts.events.PaymentReminderEvent;
import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.domain.enums.NotificationChannel;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.shared.api.InspectionContractSyncPort;
import com.smartdroneinspection.shared.api.InspectionLabelLookup;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records in-app reminders when a customer's report payment becomes overdue.
 *
 * <p>The occurrence domain already stamps {@code payment_overdue_notified_at} before this listener
 * runs, so the daily scan fires at most once per overdue window. The listener records a
 * deduplicated in-app notification for both the customer and the platform managers.
 */
@Service
public class PaymentOverdueNotificationListener {

  private static final Logger log =
      LoggerFactory.getLogger(PaymentOverdueNotificationListener.class);
  private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter VN_DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  private final NotificationRepository notificationRepository;
  private final UserAccess userAccess;
  private final Optional<InspectionLabelLookup> inspectionLabelLookup;
  private final Optional<InspectionContractSyncPort> contractSyncPort;

  public PaymentOverdueNotificationListener(
      NotificationRepository notificationRepository, UserAccess userAccess) {
    this(notificationRepository, userAccess, Optional.empty(), Optional.empty());
  }

  @Autowired
  public PaymentOverdueNotificationListener(
      NotificationRepository notificationRepository,
      UserAccess userAccess,
      Optional<InspectionLabelLookup> inspectionLabelLookup,
      Optional<InspectionContractSyncPort> contractSyncPort) {
    this.notificationRepository = notificationRepository;
    this.userAccess = userAccess;
    this.inspectionLabelLookup =
        inspectionLabelLookup != null ? inspectionLabelLookup : Optional.empty();
    this.contractSyncPort = contractSyncPort != null ? contractSyncPort : Optional.empty();
  }

  // Persist in the same transaction as the locked payment check, before the lock is released.
  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onPaymentReminder(PaymentReminderEvent event) {
    String key =
        "PAYMENT_REMINDER:"
            + event.occurrenceId()
            + ":"
            + event.daysLeft()
            + ":"
            + event.customerId();
    if (notificationRepository.existsByDeduplicationKey(key)) return;
    String asset =
        NotificationText.resolveInspectionAssetName(
            event.inspectionId(), inspectionLabelLookup, contractSyncPort);
    String reference = asset != null ? asset : "#" + event.requestId().toString().substring(0, 8);
    String amount = NotificationText.formatAmount(event.balance(), "VND");
    String due =
        DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VN_ZONE).format(event.dueAt());
    int days = event.daysLeft();
    String title =
        days == 0
            ? NotificationText.bilingual("Hôm nay là hạn thanh toán", "Payment due today")
            : NotificationText.bilingual(
                "Còn " + days + " ngày đến hạn thanh toán",
                "Payment due in " + days + (days == 1 ? " day" : " days"));
    String body =
        NotificationText.bilingual(
            reference
                + " · Kỳ "
                + event.occurrenceIndex()
                + " · Còn phải trả "
                + amount
                + ". Hạn thanh toán "
                + due
                + " (giờ Việt Nam).",
            reference
                + " · Occurrence "
                + event.occurrenceIndex()
                + " · Balance "
                + amount
                + " due by "
                + due
                + " (Vietnam time).");
    notificationRepository.saveAndFlush(
        new Notification(
            event.customerId(),
            "PAYMENT_REMINDER",
            NotificationChannel.IN_APP,
            title,
            body,
            settlementRoute("/client/inspections", event.inspectionId()),
            key));
  }

  @ApplicationModuleListener
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onPaymentOverdue(PaymentOverdueEvent event) {
    if (event == null || event.occurrenceId() == null) {
      return;
    }
    String dueLabel =
        event.paymentDueAt() != null
            ? VN_DATE_FORMAT.format(event.paymentDueAt().atZone(VN_ZONE))
            : null;
    String assetName =
        NotificationText.resolveInspectionAssetName(
            event.inspectionId(), inspectionLabelLookup, contractSyncPort);
    String title = NotificationText.bilingual("Thanh toán quá hạn", "Payment overdue");
    String viSubject =
        assetName != null ? "báo cáo kiểm định cho " + assetName : "báo cáo kiểm định";
    String enSubject =
        assetName != null ? "the inspection report for " + assetName : "the inspection report";
    String body =
        NotificationText.bilingual(
            "Khoản phí cho "
                + viSubject
                + " vẫn chưa được thanh toán"
                + (dueLabel != null ? " (hạn thanh toán " + dueLabel + ")" : "")
                + ". Vui lòng hoàn tất hóa đơn quá hạn hoặc liên hệ Quản lý dịch vụ.",
            enSubject
                + " has not been paid"
                + (dueLabel != null ? " (payment was due " + dueLabel + ")" : "")
                + ". Please settle the outstanding invoice or contact your service manager.");

    if (event.ownerCustomerId() != null) {
      save(
          event.ownerCustomerId(),
          title,
          body,
          settlementRoute("/client/inspections", event.inspectionId()),
          "PAYMENT_OVERDUE:" + event.occurrenceId() + ":" + event.ownerCustomerId());
    }

    List<ActiveUser> managers = userAccess.listActiveManagers();
    for (ActiveUser manager : managers) {
      if (manager.id() == null) {
        continue;
      }
      save(
          manager.id(),
          title,
          body,
          settlementRoute("/manager/inspections", event.inspectionId()),
          "PAYMENT_OVERDUE:" + event.occurrenceId() + ":" + manager.id());
    }

    List<ActiveUser> admins = userAccess.listActiveAdmins();
    for (ActiveUser admin : admins) {
      if (admin.id() == null) {
        continue;
      }
      save(
          admin.id(),
          title,
          body,
          "/admin/finance-history",
          "PAYMENT_OVERDUE:" + event.occurrenceId() + ":" + admin.id());
    }
  }

  private static String settlementRoute(String base, UUID inspectionId) {
    return inspectionId == null ? base : base + "/" + inspectionId + "/settlement";
  }

  private void save(UUID recipientId, String title, String body, String targetPath, String key) {
    try {
      notificationRepository.saveAndFlush(
          new Notification(
              recipientId,
              "PAYMENT_OVERDUE",
              NotificationChannel.IN_APP,
              title,
              body,
              targetPath,
              key));
    } catch (DataIntegrityViolationException ex) {
      log.info("Duplicate payment overdue notification ignored by constraint on key {}", key);
    }
  }
}
