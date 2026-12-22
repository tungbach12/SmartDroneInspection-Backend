package com.smartdroneinspection.notifications.service;

import com.smartdroneinspection.contracts.events.PaymentOverdueEvent;
import com.smartdroneinspection.contracts.events.PaymentReminderEvent;
import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.domain.enums.NotificationChannel;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.shared.api.InspectionContractSyncPort;
import com.smartdroneinspection.shared.api.InspectionLabelLookup;
import com.smartdroneinspection.users.UserAccess;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentOverdueNotificationListener {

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
    if (event.recipients().contains("CUSTOMER"))
      saveReminder(
          event,
          event.customerId(),
          title,
          body,
          settlementRoute("/client/inspections", event.inspectionId()));
    if (event.recipients().contains("MANAGER")
        && event.managerId() != null
        && userAccess
            .findActiveUser(event.managerId())
            .filter(UserAccess.ActiveUser::isServiceManager)
            .isPresent())
      saveReminder(
          event,
          event.managerId(),
          title,
          body,
          "/manager/finance-history?occurrence=" + event.occurrenceId());
    if (event.recipients().contains("ADMIN"))
      for (var admin : userAccess.listActiveAdmins())
        saveReminder(
            event,
            admin.id(),
            title,
            body,
            "/admin/finance-history?occurrence=" + event.occurrenceId());
  }

  private void saveReminder(
      PaymentReminderEvent event, UUID recipient, String title, String body, String path) {
    if (recipient == null) return;
    String key =
        "PAYMENT_REMINDER:" + event.occurrenceId() + ":" + event.daysLeft() + ":" + recipient;
    if (!notificationRepository.existsByDeduplicationKey(key))
      notificationRepository.saveAndFlush(
          new Notification(
              recipient, "PAYMENT_REMINDER", NotificationChannel.IN_APP, title, body, path, key));
  }

  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onPaymentOverdue(PaymentOverdueEvent e) {
    if (e.recipients().isEmpty()) return;
    int days = e.days();
    String title =
        NotificationText.bilingual(
            "Quá hạn thanh toán " + days + " ngày",
            "Payment overdue by " + days + (days == 1 ? " day" : " days"));
    String asset =
        NotificationText.resolveInspectionAssetName(
            e.inspectionId(), inspectionLabelLookup, contractSyncPort);
    String ref = (asset == null ? "#" + e.requestId().toString().substring(0, 8) : asset) + " · ";
    String due =
        DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VN_ZONE).format(e.paymentDueAt());
    String amount = NotificationText.formatAmount(e.balance(), "VND");
    String vi =
        ref
            + "Kỳ "
            + e.occurrenceIndex()
            + " · Còn nợ "
            + amount
            + ". Hạn "
            + due
            + " (giờ Việt Nam). ";
    String en =
        ref
            + "Occurrence "
            + e.occurrenceIndex()
            + " · Outstanding "
            + amount
            + ". Due "
            + due
            + " (Vietnam time). ";
    if (e.recipients().contains("CUSTOMER")) {
      save(
          e,
          e.ownerCustomerId(),
          "PAYMENT_OVERDUE",
          title,
          NotificationText.bilingual(
              vi
                  + (days >= e.restrictionDays()
                      ? "Quyền tạo yêu cầu mới đang tạm ngừng. Vui lòng thanh toán các khoản nợ đã đến ngưỡng hạn chế."
                      : "Vui lòng thanh toán số tiền còn nợ. Quyền tạo yêu cầu mới sẽ tạm ngừng khi quá hạn "
                          + e.restrictionDays()
                          + " ngày."),
              en
                  + (days >= e.restrictionDays()
                      ? "New requests are paused. Pay all balances that reached the restriction threshold."
                      : "Please pay the outstanding balance. New requests will be paused at "
                          + e.restrictionDays()
                          + " days overdue.")),
          settlementRoute("/client/inspections", e.inspectionId()));
    }
    boolean restricted = days >= e.restrictionDays();
    boolean planning = days >= e.planDays();
    String body =
        NotificationText.bilingual(
            vi
                + (restricted
                    ? "Công nợ kéo dài. Chuyển sang đối soát thủ công."
                    : planning
                        ? "Quản lý phụ trách cần ghi phương án xử lý, người theo dõi và ngày kiểm tra tiếp theo."
                        : "Kiểm tra công nợ và liên hệ khách hàng."),
            en
                + (restricted
                    ? "Long outstanding debt. Reconcile manually."
                    : planning
                        ? "The assigned manager must record a plan, owner and next review date."
                        : "Review the outstanding balance and contact the customer."));
    String path =
        e.inspectionId() == null
            ? "/manager/inspections"
            : "/manager/inspections/" + e.inspectionId() + "/payout";
    if (e.recipients().contains("MANAGER")
        && e.managerId() != null
        && userAccess
            .findActiveUser(e.managerId())
            .filter(UserAccess.ActiveUser::isServiceManager)
            .isPresent()) {
      save(e, e.managerId(), "PAYMENT_OVERDUE", title, body, path);
      if (e.advanceStatus() != PaymentOverdueEvent.AdvanceStatus.NONE) {
        String label =
            switch (e.advanceStatus()) {
              case READY ->
                  NotificationText.bilingual(
                      "Chưa ứng tiền cho Inspector · Quá hạn " + days + " ngày",
                      "Inspector advance outstanding · " + days + "d overdue");
              case PENDING ->
                  NotificationText.bilingual(
                      "Chưa xác nhận giao dịch ứng · Quá hạn " + days + " ngày",
                      "Advance transfer unconfirmed · " + days + "d overdue");
              default ->
                  NotificationText.bilingual(
                      "Đang chặn ứng tiền cho Inspector · Quá hạn " + days + " ngày",
                      "Inspector advance blocked · " + days + "d overdue");
            };
        String code = "SDIPAY" + e.orderCode();
        String inspector =
            userAccess
                .findActiveUser(e.inspectorId())
                .map(UserAccess.ActiveUser::fullName)
                .filter(name -> !name.isBlank())
                .orElse("#" + e.inspectorId().toString().substring(0, 8));
        String payoutRef = "[" + e.occurrenceId() + "] Inspector " + inspector + ": ";
        String net = NotificationText.formatAmount(e.advanceDue(), "VND");
        String hint =
            NotificationText.bilingual(
                vi
                    + payoutRef
                    + net
                    + ". "
                    + switch (e.advanceStatus()) {
                      case HELD -> "Khoản chi đang bị giữ để xử lý hoàn tiền.";
                      case MISSING_BANK -> "Kiểm tra thông tin ngân hàng còn thiếu của Inspector.";
                      case CONFLICT -> "Kiểm tra xung đột lệnh hoặc điều kiện chi.";
                      case PENDING ->
                          code
                              + ". Kiểm tra sao kê, SePay và mã giao dịch trước khi thao tác tiếp.";
                      default -> "Mở ứng trước qua SePay (VietQR).";
                    },
                en
                    + payoutRef
                    + net
                    + ". "
                    + switch (e.advanceStatus()) {
                      case HELD -> "Payout held for a refund.";
                      case MISSING_BANK -> "Check missing Inspector bank details.";
                      case CONFLICT -> "Check conflicting orders or payout eligibility.";
                      case PENDING ->
                          code
                              + ". Check the bank statement, SePay and transfer reference before proceeding.";
                      default -> "Open the SePay advance (VietQR).";
                    });
        save(e, e.managerId(), "INSPECTOR_ADVANCE_REMINDER", label, hint, path);
      }
    }
    if (e.recipients().contains("ADMIN"))
      for (var admin : userAccess.listActiveAdmins()) {
        save(
            e,
            admin.id(),
            "PAYMENT_OVERDUE",
            title,
            body,
            "/admin/finance-history?occurrence=" + e.occurrenceId());
      }
  }

  private static String settlementRoute(String base, UUID inspectionId) {
    return inspectionId == null ? base : base + "/" + inspectionId + "/settlement";
  }

  private void save(
      PaymentOverdueEvent event,
      UUID recipient,
      String type,
      String title,
      String body,
      String path) {
    if (recipient == null) return;
    String key = type + ":" + event.occurrenceId() + ":" + event.days() + ":" + recipient;
    if (!notificationRepository.existsByDeduplicationKey(key)) {
      notificationRepository.saveAndFlush(
          new Notification(recipient, type, NotificationChannel.IN_APP, title, body, path, key));
    }
  }
}
