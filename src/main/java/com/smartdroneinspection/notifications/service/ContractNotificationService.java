package com.smartdroneinspection.notifications.service;

import com.smartdroneinspection.contracts.events.ContractDepositSettledEvent;
import com.smartdroneinspection.contracts.events.CustomerReportAcceptedEvent;
import com.smartdroneinspection.contracts.events.InspectorPayoutSettledEvent;
import com.smartdroneinspection.contracts.events.InspectorReceivableRecoveryEvent;
import com.smartdroneinspection.contracts.events.OccurrenceRefundEvent;
import com.smartdroneinspection.contracts.events.PartnerHelpRequestedEvent;
import com.smartdroneinspection.contracts.events.ServiceQuoteAcceptedEvent;
import com.smartdroneinspection.contracts.events.ServiceQuoteSavedEvent;
import com.smartdroneinspection.contracts.events.ServiceRequestCancelledEvent;
import com.smartdroneinspection.contracts.events.ServiceRequestManagerChangedEvent;
import com.smartdroneinspection.contracts.events.SignedContractUploadedEvent;
import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.domain.enums.NotificationChannel;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractNotificationService {

  private static final Logger log = LoggerFactory.getLogger(ContractNotificationService.class);
  private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter VN_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  private final NotificationRepository notificationRepository;
  private final UserAccess userAccess;

  public ContractNotificationService(
      NotificationRepository notificationRepository, UserAccess userAccess) {
    this.notificationRepository = notificationRepository;
    this.userAccess = userAccess;
  }

  @Transactional
  public void recordManagerChanged(ServiceRequestManagerChangedEvent event) {
    if (event == null || event.requestId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String desc = NotificationText.safeOrFallback(event.requestDescription(), "Service request");
    if (event.newManagerId() != null) {
      String key =
          "SR_MANAGER_ASSIGNED:" + event.requestId() + ":" + event.newManagerId() + ":" + epoch;
      save(
          event.newManagerId(),
          "SERVICE_REQUEST_ASSIGNED",
          NotificationText.bilingual(
              "Được giao yêu cầu dịch vụ", "Service request assigned to you"),
          NotificationText.bilingual(
              "Admin đã phân công bạn phụ trách yêu cầu dịch vụ \"" + desc + "\".",
              "An administrator assigned you to manage service request \"" + desc + "\"."),
          "/manager/contracts?requestId=" + event.requestId(),
          key);
    }
    if (event.previousManagerId() != null
        && !event.previousManagerId().equals(event.newManagerId())) {
      String key =
          "SR_MANAGER_UNASSIGNED:"
              + event.requestId()
              + ":"
              + event.previousManagerId()
              + ":"
              + epoch;
      save(
          event.previousManagerId(),
          "SERVICE_REQUEST_UNASSIGNED",
          NotificationText.bilingual("Thay đổi phân công yêu cầu", "Service request unassigned"),
          NotificationText.bilingual(
              "Yêu cầu dịch vụ \"" + desc + "\" không còn thuộc quyền phụ trách của bạn.",
              "Service request \"" + desc + "\" is no longer assigned to you."),
          "/manager/contracts",
          key);
    }
  }

  @Transactional
  public void recordQuoteSaved(ServiceQuoteSavedEvent event) {
    if (event == null || event.requestId() == null || event.ownerCustomerId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String desc = NotificationText.safeOrFallback(event.description(), "Service request");
    String priceLabel = formatAmount(event.pricePerOccurrenceVnd(), event.currency());
    String eventType = event.revised() ? "QUOTE_UPDATED" : "QUOTE_ISSUED";
    String title =
        event.revised()
            ? NotificationText.bilingual("Báo giá đã được cập nhật", "Quotation updated")
            : NotificationText.bilingual("Có báo giá mới", "New quotation available");
    String body =
        event.revised()
            ? NotificationText.bilingual(
                "Quản lý dịch vụ đã cập nhật báo giá ("
                    + priceLabel
                    + ") cho yêu cầu \""
                    + desc
                    + "\". Vui lòng xem lại và xác nhận.",
                "The service manager updated the quotation ("
                    + priceLabel
                    + ") for \""
                    + desc
                    + "\". Please review and respond.")
            : NotificationText.bilingual(
                "Quản lý dịch vụ đã gửi báo giá ("
                    + priceLabel
                    + ") cho yêu cầu \""
                    + desc
                    + "\". Vui lòng kiểm tra và chấp nhận để tiếp tục.",
                "A quotation ("
                    + priceLabel
                    + ") has been issued for \""
                    + desc
                    + "\". Please review and accept to proceed.");
    save(
        event.ownerCustomerId(),
        eventType,
        title,
        body,
        "/client/contracts?requestId=" + event.requestId(),
        eventType + ":" + event.requestId() + ":" + epoch + ":" + event.ownerCustomerId());
  }

  @Transactional
  public void recordQuoteAccepted(ServiceQuoteAcceptedEvent event) {
    if (event == null || event.requestId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String desc = NotificationText.safeOrFallback(event.description(), "Service request");
    String title =
        NotificationText.bilingual(
            "Khách hàng đã chấp nhận báo giá", "Customer accepted quotation");
    String body =
        NotificationText.bilingual(
            "Khách hàng đã đồng ý báo giá cho yêu cầu \""
                + desc
                + "\". Vui lòng tải lên hợp đồng đã ký và điều phối kiểm định.",
            "The customer accepted the quotation for \""
                + desc
                + "\". Please upload the signed contract and dispatch inspection.");
    notifyAssignedOrAllManagers(
        event.assignedManagerId(),
        "QUOTE_ACCEPTED",
        title,
        body,
        "/manager/contracts?requestId=" + event.requestId(),
        "QUOTE_ACCEPTED:" + event.requestId() + ":" + epoch);
  }

  @Transactional
  public void recordSignedContractUploaded(SignedContractUploadedEvent event) {
    if (event == null || event.requestId() == null || event.ownerCustomerId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String desc = NotificationText.safeOrFallback(event.description(), "Service request");
    save(
        event.ownerCustomerId(),
        "SIGNED_CONTRACT_UPLOADED",
        NotificationText.bilingual("Đã tải lên hợp đồng đã ký", "Signed contract uploaded"),
        NotificationText.bilingual(
            "Hợp đồng đã ký cho yêu cầu \""
                + desc
                + "\" đã được lưu lên hệ thống. Vui lòng hoàn tất thanh toán đặt cọc để mở khóa điều phối.",
            "The signed contract for \""
                + desc
                + "\" has been uploaded. Please complete the contract deposit payment to unlock crew dispatch."),
        "/client/contracts?requestId=" + event.requestId(),
        "SIGNED_CONTRACT_UPLOADED:"
            + event.requestId()
            + ":"
            + epoch
            + ":"
            + event.ownerCustomerId());
  }

  @Transactional
  public void recordContractDepositSettled(ContractDepositSettledEvent event) {
    if (event == null || event.requestId() == null || event.ownerCustomerId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String desc = NotificationText.safeOrFallback(event.description(), "Service request");
    String amountLabel = formatAmount(event.depositAmount(), "VND");
    String rateLabel =
        event.depositRate() != null
            ? event.depositRate().stripTrailingZeros().toPlainString()
            : "30";
    String refLabel = NotificationText.safeOrFallback(event.depositReference(), "N/A");
    String methodLabel = NotificationText.safeOrFallback(event.depositMethod(), "DEPOSIT");
    save(
        event.ownerCustomerId(),
        "CONTRACT_DEPOSIT_SETTLED",
        NotificationText.bilingual(
            "Đã xác nhận đặt cọc " + rateLabel + "%", rateLabel + "% contract deposit confirmed"),
        NotificationText.bilingual(
            "Khoản đặt cọc "
                + amountLabel
                + " ("
                + methodLabel
                + " · "
                + refLabel
                + ") cho yêu cầu \""
                + desc
                + "\" đã được ghi nhận.",
            "Your "
                + amountLabel
                + " deposit ("
                + methodLabel
                + " · "
                + refLabel
                + ") for \""
                + desc
                + "\" has been confirmed."),
        "/client/contracts?requestId=" + event.requestId(),
        "CONTRACT_DEPOSIT_SETTLED:"
            + event.requestId()
            + ":"
            + epoch
            + ":"
            + event.ownerCustomerId());
    notifyAssignedOrAllManagers(
        event.assignedManagerId(),
        "CONTRACT_DEPOSIT_SETTLED",
        NotificationText.bilingual(
            "Khách hàng đã đặt cọc " + rateLabel + "%",
            "Customer settled " + rateLabel + "% deposit"),
        NotificationText.bilingual(
            "Hợp đồng \""
                + desc
                + "\" đã nhận đủ cọc "
                + amountLabel
                + " ("
                + methodLabel
                + " · "
                + refLabel
                + ") và sẵn sàng điều phối đội bay.",
            "Contract \""
                + desc
                + "\" received its "
                + amountLabel
                + " deposit ("
                + methodLabel
                + " · "
                + refLabel
                + ") and is ready for crew dispatch."),
        "/manager/contracts?requestId=" + event.requestId(),
        "CONTRACT_DEPOSIT_SETTLED:" + event.requestId() + ":" + epoch);
    notifyAllAdmins(
        "CONTRACT_DEPOSIT_SETTLED",
        NotificationText.bilingual(
            "Ghi nhận đặt cọc " + rateLabel + "%", rateLabel + "% contract deposit recorded"),
        NotificationText.bilingual(
            "Hợp đồng \""
                + desc
                + "\" đã ghi nhận cọc "
                + amountLabel
                + " ("
                + methodLabel
                + " · "
                + refLabel
                + ").",
            "Contract \""
                + desc
                + "\" recorded a "
                + amountLabel
                + " deposit ("
                + methodLabel
                + " · "
                + refLabel
                + ")."),
        "/admin/contracts?requestId=" + event.requestId(),
        "CONTRACT_DEPOSIT_SETTLED_ADMIN:" + event.requestId() + ":" + epoch);
  }

  @Transactional
  public void recordCustomerReportAccepted(CustomerReportAcceptedEvent event) {
    if (event == null || event.occurrenceId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String dueLabel =
        event.paymentDueAt() != null ? VN_DATE.format(event.paymentDueAt().atZone(VN_ZONE)) : null;
    String targetPath =
        event.inspectionId() != null
            ? "/manager/inspections/" + event.inspectionId() + "/settlement"
            : "/manager/contracts?requestId=" + event.requestId();
    String title =
        NotificationText.bilingual(
            "Khách hàng đã nghiệm thu báo cáo", "Customer accepted inspection report");
    String body =
        NotificationText.bilingual(
            "Khách hàng đã chấp nhận báo cáo kiểm tra"
                + (dueLabel != null ? " (hạn thanh toán đến " + dueLabel + ")" : "")
                + ". Đơn hàng đã chuyển sang trạng thái chờ thanh toán.",
            "The customer accepted the inspection report"
                + (dueLabel != null ? " (payment due by " + dueLabel + ")" : "")
                + ". The invoice is now awaiting settlement.");
    notifyAssignedOrAllManagers(
        event.assignedManagerId(),
        "REPORT_ACCEPTED_BY_CUSTOMER",
        title,
        body,
        targetPath,
        "REPORT_ACCEPTED_BY_CUSTOMER:" + event.occurrenceId() + ":" + epoch);
  }

  @Transactional
  public void recordInspectorPayoutSettled(InspectorPayoutSettledEvent event) {
    if (event == null || event.occurrenceId() == null) {
      return;
    }
    long epoch = epochOf(event.settledAt());
    String amountLabel = formatAmount(event.netPayoutAmount(), "VND");
    String refLabel = NotificationText.safeOrFallback(event.payoutReference(), "N/A");
    boolean isAdvance = event.advancePayout();
    String eventType = isAdvance ? "PAYOUT_ADVANCED" : "PAYOUT_SETTLED";

    if (event.inspectorId() != null) {
      String title =
          isAdvance
              ? NotificationText.bilingual(
                  "Đã chi tạm ứng thù lao kiểm định", "Inspector advance payout settled")
              : NotificationText.bilingual(
                  "Đã chi trả thù lao kiểm định", "Inspector payout settled");
      String body =
          isAdvance
              ? NotificationText.bilingual(
                  "Nền tảng đã chi tạm ứng "
                      + amountLabel
                      + " cho bạn do Customer thanh toán quá hạn (Mã đối soát: "
                      + refLabel
                      + ").",
                  "The platform advanced your payout of "
                      + amountLabel
                      + " while Customer payment is overdue (Ref: "
                      + refLabel
                      + ").")
              : NotificationText.bilingual(
                  "Khoản chi trả "
                      + amountLabel
                      + " đã được thanh toán (Mã đối soát: "
                      + refLabel
                      + ").",
                  "Your payout of " + amountLabel + " has been settled (Ref: " + refLabel + ").");
      save(
          event.inspectorId(),
          eventType,
          title,
          body,
          "/operations/finance-history?occurrence=" + event.occurrenceId(),
          eventType + ":" + event.occurrenceId() + ":" + epoch + ":" + event.inspectorId());
    }
    if (event.automaticWebhook()) {
      String targetPath =
          event.inspectionId() != null
              ? "/manager/inspections/" + event.inspectionId() + "/payout"
              : "/manager/payout-settlements?occurrence=" + event.occurrenceId();
      String mgrTitle =
          isAdvance
              ? NotificationText.bilingual(
                  "SePay đã xác nhận chi tạm ứng Inspector",
                  "SePay confirmed inspector advance payout")
              : NotificationText.bilingual(
                  "SePay đã xác nhận chi trả Inspector", "SePay confirmed inspector payout");
      String mgrBody =
          isAdvance
              ? NotificationText.bilingual(
                  "Giao dịch chi tạm ứng "
                      + amountLabel
                      + " cho kiểm định viên (đơn Customer quá hạn) đã đối soát tự động qua SePay (Mã: "
                      + refLabel
                      + ").",
                  "Inspector advance payout of "
                      + amountLabel
                      + " for an overdue Customer payment was confirmed automatically via SePay (Ref: "
                      + refLabel
                      + ").")
              : NotificationText.bilingual(
                  "Giao dịch chi trả "
                      + amountLabel
                      + " cho kiểm định viên đã đối soát tự động (Mã: "
                      + refLabel
                      + ").",
                  "Inspector payout of "
                      + amountLabel
                      + " was confirmed automatically via SePay (Ref: "
                      + refLabel
                      + ").");
      notifyAssignedOrAllManagers(
          event.assignedManagerId(),
          eventType,
          mgrTitle,
          mgrBody,
          targetPath,
          eventType + "_MGR:" + event.occurrenceId() + ":" + epoch);
    }
    if (isAdvance) {
      String adminTitle =
          NotificationText.bilingual(
              "Nền tảng đã chi tạm ứng cho Inspector", "Platform advance payout recorded");
      String adminBody =
          NotificationText.bilingual(
              "Quỹ nền tảng đã chi tạm ứng "
                  + amountLabel
                  + " cho Inspector do Customer thanh toán quá hạn (Mã đối soát: "
                  + refLabel
                  + "). Khoản ứng sẽ tự động thu hồi khi Customer thanh toán.",
              "The platform advanced "
                  + amountLabel
                  + " to the Inspector for an overdue Customer payment (Ref: "
                  + refLabel
                  + "). It will be recovered automatically when the Customer settles.");
      for (ActiveUser admin : userAccess.listActiveAdmins()) {
        if (admin.id() == null) {
          continue;
        }
        save(
            admin.id(),
            "PAYOUT_ADVANCED",
            adminTitle,
            adminBody,
            "/admin/finance-history?tab=payouts&occurrence=" + event.occurrenceId(),
            "PAYOUT_ADVANCED_ADMIN:" + event.occurrenceId() + ":" + epoch + ":" + admin.id());
      }
    }
  }

  @Transactional
  public void recordOccurrenceRefund(OccurrenceRefundEvent event) {
    if (event == null || event.refundId() == null || event.eventKind() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String amountLabel = event.amount() != null ? formatAmount(event.amount(), "VND") : "";
    String refLabel = NotificationText.safeOrFallback(event.reference(), "");
    String reasonLabel = NotificationText.safeOrFallback(event.reason(), "");

    switch (event.eventKind()) {
      case "APPROVED" -> {
        save(
            event.ownerCustomerId(),
            "REFUND_APPROVED",
            NotificationText.bilingual("Đã duyệt hoàn tiền", "Refund approved"),
            NotificationText.bilingual(
                "Đã duyệt hoàn " + amountLabel + ". Đang chờ chuyển khoản.",
                "Full refund approved for " + amountLabel + ". Transfer pending."),
            "/client/finance-history",
            "REFUND_APPROVED:" + event.refundId());
      }
      case "INITIATED" -> {
        if (event.assignedManagerId() != null) {
          save(
              event.assignedManagerId(),
              "REFUND_INITIATED",
              NotificationText.bilingual("Yêu cầu hoàn tiền mới", "New refund request"),
              NotificationText.bilingual(
                  "Khách hàng yêu cầu hoàn " + amountLabel + ". Mã " + refLabel,
                  "Customer requested a full refund of " + amountLabel + ". Ref " + refLabel),
              "/manager/finance-history?occurrence=" + event.occurrenceId(),
              "REFUND_INITIATED:" + event.refundId() + ":" + event.assignedManagerId());
        }
        if (event.ownerCustomerId() != null) {
          save(
              event.ownerCustomerId(),
              "REFUND_INITIATED",
              NotificationText.bilingual(
                  "Đã khởi tạo yêu cầu hoàn tiền", "Refund request initiated"),
              NotificationText.bilingual(
                  "Yêu cầu hoàn tiền "
                      + amountLabel
                      + " đang được xử lý"
                      + (reasonLabel.isEmpty() ? "." : " (Lý do: " + reasonLabel + ")."),
                  "A refund of "
                      + amountLabel
                      + " has been initiated"
                      + (reasonLabel.isEmpty() ? "." : " (Reason: " + reasonLabel + ").")),
              "/client/finance-history",
              "REFUND_INITIATED:" + event.refundId() + ":" + event.ownerCustomerId());
        }
        if (event.inspectorId() != null) {
          save(
              event.inspectorId(),
              "REFUND_INITIATED",
              NotificationText.bilingual("Yêu cầu hoàn tiền đã được mở", "Customer refund opened"),
              NotificationText.bilingual(
                  "Một yêu cầu hoàn tiền ("
                      + amountLabel
                      + ") đã được mở trên lượt kiểm tra của bạn; khoản chi trả thù lao của bạn không bị tạm giữ.",
                  "A refund ("
                      + amountLabel
                      + ") was opened on your assigned occurrence; your payout is not held."),
              "/operations/finance-history",
              "REFUND_INITIATED:" + event.refundId() + ":" + event.inspectorId());
        }
      }
      case "COMPLETED" -> {
        if (event.ownerCustomerId() != null) {
          save(
              event.ownerCustomerId(),
              "REFUND_COMPLETED",
              NotificationText.bilingual("Hoàn tiền đã hoàn tất", "Refund completed"),
              NotificationText.bilingual(
                  "Giao dịch hoàn tiền đã được chuyển khoản thành công"
                      + (refLabel.isEmpty() ? "." : " (Mã tham chiếu: " + refLabel + ")."),
                  "Your refund transfer has been completed"
                      + (refLabel.isEmpty() ? "." : " (Ref: " + refLabel + ").")),
              "/client/finance-history",
              "REFUND_COMPLETED:" + event.refundId() + ":" + event.ownerCustomerId());
        }
        if (event.inspectorId() != null) {
          save(
              event.inspectorId(),
              "REFUND_COMPLETED",
              NotificationText.bilingual(
                  "Đã chốt đối soát hoàn tiền", "Refund reconciliation completed"),
              NotificationText.bilingual(
                  "Khoản hoàn tiền khách hàng đã hoàn tất đối soát (Mã: "
                      + (refLabel.isEmpty() ? "N/A" : refLabel)
                      + "). Vui lòng kiểm tra số dư chi trả hoặc công nợ trong Lịch sử thanh toán.",
                  "Customer refund reconciliation is complete (Ref: "
                      + (refLabel.isEmpty() ? "N/A" : refLabel)
                      + "). Check your updated payout/receivable summary in Payment history."),
              "/operations/finance-history",
              "REFUND_COMPLETED:" + event.refundId() + ":" + event.inspectorId());
        }
      }
      case "CANCELLED" -> {
        if (event.ownerCustomerId() != null) {
          save(
              event.ownerCustomerId(),
              "REFUND_CANCELLED",
              NotificationText.bilingual("Yêu cầu hoàn tiền bị từ chối", "Refund request declined"),
              NotificationText.bilingual(
                  "Yêu cầu hoàn tiền đã bị từ chối"
                      + (reasonLabel.isEmpty() ? "." : " (Lý do: " + reasonLabel + ")."),
                  "The pending refund request was declined"
                      + (reasonLabel.isEmpty() ? "." : " (Reason: " + reasonLabel + ").")),
              "/client/finance-history",
              "REFUND_CANCELLED:" + event.refundId() + ":" + epoch + ":" + event.ownerCustomerId());
        }
        if (event.inspectorId() != null) {
          save(
              event.inspectorId(),
              "REFUND_CANCELLED",
              NotificationText.bilingual("Yêu cầu hoàn tiền đã bị hủy", "Refund request cancelled"),
              NotificationText.bilingual(
                  "Yêu cầu hoàn tiền đang chờ trên lượt kiểm tra của bạn đã bị hủy.",
                  "The pending refund request on your assigned occurrence was cancelled."),
              "/operations/finance-history",
              "REFUND_CANCELLED:" + event.refundId() + ":" + epoch + ":" + event.inspectorId());
        }
      }
      default -> log.debug("Ignoring unknown OccurrenceRefundEvent kind {}", event.eventKind());
    }
  }

  @Transactional
  public void recordInspectorReceivableRecovery(InspectorReceivableRecoveryEvent event) {
    if (event == null || event.receivableId() == null || event.inspectorId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String amountLabel = formatAmount(event.recoveredAmount(), "VND");
    String refLabel = NotificationText.safeOrFallback(event.externalReference(), "N/A");
    save(
        event.inspectorId(),
        "RECEIVABLE_RECOVERY_RECORDED",
        NotificationText.bilingual(
            "Đã ghi nhận thu hồi công nợ hoàn tiền", "Refund receivable recovery recorded"),
        NotificationText.bilingual(
            "Quản lý đã ghi nhận khoản thu hồi " + amountLabel + " (Mã: " + refLabel + ").",
            "A receivable recovery of " + amountLabel + " was recorded (Ref: " + refLabel + ")."),
        "/operations/finance-history",
        "RECEIVABLE_RECOVERY:" + event.receivableId() + ":" + epoch + ":" + event.inspectorId());
  }

  private void notifyAllAdmins(
      String type, String title, String body, String targetPath, String dedupPrefix) {
    List<ActiveUser> admins = userAccess.listActiveAdmins();
    for (ActiveUser admin : admins) {
      if (admin.id() != null) {
        save(admin.id(), type, title, body, targetPath, dedupPrefix + ":" + admin.id());
      }
    }
  }

  @Transactional
  public void recordServiceRequestCancelled(ServiceRequestCancelledEvent event) {
    if (event == null || event.requestId() == null || event.ownerCustomerId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String desc = NotificationText.safeOrFallback(event.description(), "Service request");
    String reasonLabel = NotificationText.safeOrFallback(event.reason(), "");
    save(
        event.ownerCustomerId(),
        "SERVICE_REQUEST_CANCELLED",
        NotificationText.bilingual("Yêu cầu dịch vụ đã bị hủy", "Service request cancelled"),
        NotificationText.bilingual(
            "Quản lý đã hủy yêu cầu dịch vụ \""
                + desc
                + "\""
                + (reasonLabel.isEmpty() ? "." : " (Lý do: " + reasonLabel + ")."),
            "The manager cancelled service request \""
                + desc
                + "\""
                + (reasonLabel.isEmpty() ? "." : " (Reason: " + reasonLabel + ").")),
        "/client/contracts?requestId=" + event.requestId(),
        "SERVICE_REQUEST_CANCELLED:"
            + event.requestId()
            + ":"
            + epoch
            + ":"
            + event.ownerCustomerId());
  }

  @Transactional
  public void recordPartnerHelpRequested(PartnerHelpRequestedEvent event) {
    if (event == null || event.requestId() == null || event.inspectorId() == null) {
      return;
    }
    long epoch = epochOf(event.occurredAt());
    String inspectorLabel = NotificationText.safeOrFallback(event.inspectorName(), "Inspector");
    String requestLabel = NotificationText.safeOrFallback(event.requestLabel(), "Service request");
    ParsedNeedHelp parsed = parseNeedHelp(event.rawBody());

    String title =
        switch (parsed.urgency()) {
          case "URGENT" ->
              NotificationText.bilingual("Cần hỗ trợ · Khẩn cấp", "Need help · Urgent");
          case "HIGH" ->
              NotificationText.bilingual("Cần hỗ trợ · Ưu tiên cao", "Need help · High priority");
          default -> NotificationText.bilingual("Cần hỗ trợ từ Inspector", "Inspector needs help");
        };

    String enReason = localizeHelpReason(parsed.reason(), false);
    String viReason = localizeHelpReason(parsed.reason(), true);
    String preview = truncatePreview(parsed.note(), 90);
    String noteSuffix = preview.isEmpty() ? "" : ": " + preview;
    String viCompactLine =
        inspectorLabel
            + " · "
            + requestLabel
            + (viReason != null ? " (" + viReason + ")" : "")
            + noteSuffix;
    String enCompactLine =
        inspectorLabel
            + " · "
            + requestLabel
            + (enReason != null ? " (" + enReason + ")" : "")
            + noteSuffix;

    String body = NotificationText.bilingual(viCompactLine, enCompactLine);

    String dedupPrefix =
        "INSPECTOR_NEED_HELP:" + (event.messageId() != null ? event.messageId() : epoch);
    notifyAssignedOrAllManagers(
        event.assignedManagerId(),
        "INSPECTOR_NEED_HELP",
        title,
        body,
        "/manager/messages?partnerRequestId="
            + event.requestId()
            + "&inspectorId="
            + event.inspectorId(),
        dedupPrefix);
  }

  private record ParsedNeedHelp(String urgency, String reason, String note) {}

  private static ParsedNeedHelp parseNeedHelp(String rawBody) {
    if (rawBody == null || rawBody.isBlank()) {
      return new ParsedNeedHelp("NORMAL", null, "");
    }
    String trimmed = rawBody.trim();
    if (!trimmed.startsWith("[")) {
      return new ParsedNeedHelp("NORMAL", null, trimmed);
    }
    int closeIdx = trimmed.indexOf(']');
    if (closeIdx <= 0) {
      return new ParsedNeedHelp("NORMAL", null, trimmed);
    }
    String header = trimmed.substring(1, closeIdx).trim();
    String afterBracket = trimmed.substring(closeIdx + 1);
    int newlineIdx = afterBracket.indexOf('\n');
    String note =
        newlineIdx >= 0 ? afterBracket.substring(newlineIdx + 1).trim() : afterBracket.trim();

    String urgency = "NORMAL";
    String reason = null;
    String[] tokens = header.split("[·|]");
    for (int i = 1; i < tokens.length; i++) {
      String token = tokens[i].trim();
      if (token.isEmpty()) {
        continue;
      }
      String normalized = token.toUpperCase(Locale.ROOT);
      if ("URGENT".equals(normalized) || "KHẨN CẤP".equals(normalized)) {
        urgency = "URGENT";
      } else if ("PRIORITY".equals(normalized)
          || "ƯU TIÊN".equals(normalized)
          || "HIGH".equals(normalized)
          || "HIGH PRIORITY".equals(normalized)
          || "ƯU TIÊN CAO".equals(normalized)) {
        urgency = "HIGH";
      } else if (reason == null) {
        reason = token;
      }
    }
    return new ParsedNeedHelp(urgency, reason, note);
  }

  private static String localizeHelpReason(String rawReason, boolean vi) {
    if (rawReason == null || rawReason.isBlank()) {
      return null;
    }
    String normalized = rawReason.trim().toLowerCase(Locale.ROOT);
    return switch (normalized) {
      case "flight permit / airspace", "giấy phép bay / vùng trời" ->
          vi ? "Giấy phép bay / vùng trời" : "Flight permit / airspace";
      case "drone / equipment issue", "sự cố drone / thiết bị" ->
          vi ? "Sự cố Drone / thiết bị" : "Drone / equipment issue";
      case "weather / site access", "thời tiết / tiếp cận hiện trường" ->
          vi ? "Thời tiết / tiếp cận hiện trường" : "Weather / site access";
      case "schedule / personal issue", "lịch trình / cá nhân" ->
          vi ? "Lịch trình / cá nhân" : "Schedule / personal issue";
      case "evidence / report issue", "tư liệu / báo cáo" ->
          vi ? "Tư liệu / báo cáo" : "Evidence / report issue";
      case "other", "khác" -> vi ? "Khác" : "Other";
      default -> rawReason.trim();
    };
  }

  private static String truncatePreview(String text, int maxLength) {
    if (text == null || text.isBlank()) {
      return "";
    }
    String singleLine = text.replaceAll("\\s+", " ").trim();
    if (singleLine.length() <= maxLength) {
      return singleLine;
    }
    return singleLine.substring(0, Math.max(0, maxLength - 3)).trim() + "...";
  }

  private void notifyAssignedOrAllManagers(
      UUID assignedManagerId,
      String type,
      String title,
      String body,
      String targetPath,
      String dedupPrefix) {
    if (assignedManagerId != null) {
      ActiveUser manager = userAccess.findActiveUser(assignedManagerId).orElse(null);
      if (manager != null && manager.hasRole("MANAGER")) {
        save(
            assignedManagerId,
            type,
            title,
            body,
            targetPath,
            dedupPrefix + ":" + assignedManagerId);
        return;
      }
    }
    List<ActiveUser> managers = userAccess.listActiveManagers();
    for (ActiveUser manager : managers) {
      if (manager.id() != null) {
        save(manager.id(), type, title, body, targetPath, dedupPrefix + ":" + manager.id());
      }
    }
  }

  private void save(
      UUID recipientId,
      String eventType,
      String title,
      String body,
      String targetPath,
      String dedupKey) {
    NotificationText.saveWithDeduplication(
        notificationRepository,
        new Notification(
            recipientId, eventType, NotificationChannel.IN_APP, title, body, targetPath, dedupKey),
        dedupKey,
        log);
  }

  private static long epochOf(Instant instant) {
    return instant != null ? instant.getEpochSecond() : Instant.now().getEpochSecond();
  }

  private static String formatAmount(BigDecimal amount, String currency) {
    return NotificationText.formatAmount(amount, currency);
  }
}
