package com.smartdroneinspection.notifications.service;

import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.domain.enums.NotificationChannel;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.shared.api.InspectionContractSyncPort;
import com.smartdroneinspection.shared.api.InspectionLabelLookup;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InspectionNotificationService {

  private static final Logger log = LoggerFactory.getLogger(InspectionNotificationService.class);
  private static final ZoneId DISPLAY_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter LOCAL_SCHEDULE_FORMAT =
      DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

  private final NotificationRepository notificationRepository;
  private final UserAccess userAccess;
  private final Optional<InspectionContractSyncPort> contractSyncPort;
  private final Optional<InspectionLabelLookup> inspectionLabelLookup;

  public InspectionNotificationService(
      NotificationRepository notificationRepository, UserAccess userAccess) {
    this(notificationRepository, userAccess, Optional.empty(), Optional.empty());
  }

  public InspectionNotificationService(
      NotificationRepository notificationRepository,
      UserAccess userAccess,
      Optional<InspectionContractSyncPort> contractSyncPort) {
    this(notificationRepository, userAccess, contractSyncPort, Optional.empty());
  }

  @Autowired
  public InspectionNotificationService(
      NotificationRepository notificationRepository,
      UserAccess userAccess,
      Optional<InspectionContractSyncPort> contractSyncPort,
      Optional<InspectionLabelLookup> inspectionLabelLookup) {
    this.notificationRepository = notificationRepository;
    this.userAccess = userAccess;
    this.contractSyncPort = contractSyncPort != null ? contractSyncPort : Optional.empty();
    this.inspectionLabelLookup =
        inspectionLabelLookup != null ? inspectionLabelLookup : Optional.empty();
  }

  @Transactional
  public void recordInspectionAssignment(
      UUID inspectionId, UUID ownerCustomerId, UUID inspectorId, Instant plannedStartAt) {
    recordInspectionAssignment(
        inspectionId, ownerCustomerId, inspectorId, plannedStartAt, false, false);
  }

  @Transactional
  public void recordInspectionAssignment(
      UUID inspectionId,
      UUID ownerCustomerId,
      UUID inspectorId,
      Instant plannedStartAt,
      boolean reassignment) {
    recordInspectionAssignment(
        inspectionId, ownerCustomerId, inspectorId, plannedStartAt, reassignment, false);
  }

  @Transactional
  public void recordInspectionAssignment(
      UUID inspectionId,
      UUID ownerCustomerId,
      UUID inspectorId,
      Instant plannedStartAt,
      boolean reassignment,
      boolean droneOnlyChange) {
    if (inspectionId == null || inspectorId == null) {
      log.warn(
          "Skipping inspection assignment notification: required identifiers missing (inspectionId={}, inspectorId={})",
          inspectionId,
          inspectorId);
      return;
    }

    ActiveUser recipient = userAccess.findActiveUser(inspectorId).orElse(null);
    if (recipient == null) {
      log.warn(
          "Cannot record inspection assignment notification: inspector {} is not active",
          inspectorId);
      return;
    }

    if (!recipient.hasRole("INSPECTOR")) {
      log.warn(
          "Cannot record inspection assignment notification: user {} lacks INSPECTOR role",
          inspectorId);
      return;
    }

    String eventType = droneOnlyChange ? "INSPECTION_DRONE_CHANGED" : "INSPECTION_ASSIGNED";
    String deduplicationKey =
        droneOnlyChange
            ? "INSPECTION_DRONE_CHANGED:"
                + inspectionId
                + ":"
                + inspectorId
                + ":"
                + Instant.now().getEpochSecond()
            : reassignment
                ? "INSPECTION_ASSIGNED:"
                    + inspectionId
                    + ":"
                    + inspectorId
                    + ":"
                    + Instant.now().getEpochSecond()
                : "INSPECTION_ASSIGNED:" + inspectionId + ":" + inspectorId;
    String assetName = resolveAssetName(inspectionId);
    if (notificationRepository.existsByDeduplicationKey(deduplicationKey)) {
      log.info("Duplicate inspection assignment notification ignored for key {}", deduplicationKey);
    } else {
      String title =
          droneOnlyChange
              ? NotificationText.bilingual("Đã đổi Drone phân công", "Assigned drone updated")
              : NotificationText.bilingual("Đã phân công kiểm tra", "Inspection Assigned");
      String viDroneLabel = assetName != null ? assetName : "nhiệm vụ này";
      String enDroneLabel = assetName != null ? assetName : "this inspection";
      String body =
          droneOnlyChange
              ? NotificationText.bilingual(
                  viDroneLabel + " · Vui lòng tải giấy phép bay cập nhật cho Drone mới.",
                  enDroneLabel + " · Please upload an updated flight permit for the new drone.")
              : assetName != null
                  ? NotificationText.bilingual(
                      "Bạn đã được phân công kiểm định " + assetName + ".",
                      "You have been assigned to inspect " + assetName + ".")
                  : NotificationText.bilingual(
                      "Bạn đã được phân công một nhiệm vụ kiểm định mới.",
                      "You have been assigned to a new inspection.");
      String targetPath =
          recipient.isInspectorPartner()
              ? "/operations/inspections/" + inspectionId
              : "/inspections/" + inspectionId;

      Notification notification =
          new Notification(
              inspectorId,
              eventType,
              NotificationChannel.IN_APP,
              title,
              body,
              targetPath,
              deduplicationKey);

      saveWithDeduplication(notification, deduplicationKey);
    }

    if (!reassignment
        && !droneOnlyChange
        && ownerCustomerId != null
        && !ownerCustomerId.equals(inspectorId)) {
      String customerKey =
          "INSPECTION_ASSIGNED:" + inspectionId + ":" + inspectorId + ":" + ownerCustomerId;
      if (notificationRepository.existsByDeduplicationKey(customerKey)) {
        log.info(
            "Duplicate customer inspection assignment notification ignored for key {}",
            customerKey);
      } else {
        String inspectorLabel =
            recipient.fullName() != null && !recipient.fullName().isBlank()
                ? recipient.fullName().trim()
                : "Inspector";
        String scheduleVi =
            plannedStartAt != null
                ? " lúc " + LOCAL_SCHEDULE_FORMAT.format(plannedStartAt.atZone(DISPLAY_ZONE))
                : "";
        String scheduleEn =
            plannedStartAt != null
                ? " scheduled for "
                    + LOCAL_SCHEDULE_FORMAT.format(plannedStartAt.atZone(DISPLAY_ZONE))
                : "";
        String viInspectionTarget =
            assetName != null ? "đợt kiểm tra " + assetName : "đợt kiểm tra này";
        String enInspectionTarget = assetName != null ? assetName : "this inspection";
        Notification customerNotification =
            new Notification(
                ownerCustomerId,
                "INSPECTION_ASSIGNED",
                NotificationChannel.IN_APP,
                NotificationText.bilingual(
                    "Quản lý đã phân công tổ bay", "Inspection crew assigned"),
                NotificationText.bilingual(
                    "Quản lý đã phân công Kỹ thuật viên "
                        + inspectorLabel
                        + " cho "
                        + viInspectionTarget
                        + scheduleVi
                        + " và đang chờ Kỹ thuật viên xác nhận nhận lịch.",
                    "The Manager assigned Inspector "
                        + inspectorLabel
                        + " to "
                        + enInspectionTarget
                        + scheduleEn
                        + " and is awaiting Inspector acceptance."),
                "/client/inspections/" + inspectionId + "/tracking",
                customerKey);
        saveWithDeduplication(customerNotification, customerKey);
      }
    }
  }

  @Transactional
  public void recordFieldSessionAborted(
      UUID inspectionId, UUID ownerCustomerId, UUID inspectorId, String abortReason) {
    recordFieldSessionAborted(inspectionId, ownerCustomerId, inspectorId, abortReason, false);
  }

  @Transactional
  public void recordFieldSessionAborted(
      UUID inspectionId,
      UUID ownerCustomerId,
      UUID inspectorId,
      String abortReason,
      boolean windowExpired) {
    if (inspectionId == null || !windowExpired) {
      return;
    }

    String deduplicationKey =
        "SESSION_ABORTED:" + inspectionId + ":" + Instant.now().getEpochSecond();
    String reasonText =
        abortReason != null && !abortReason.isBlank() ? abortReason : "sự cố thực địa";
    String viLabel = formatInspectionLabel(inspectionId, "Đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "This inspection");
    String title =
        NotificationText.bilingual(
            "Phiên bay dừng · Quá khung giờ", "Session stopped · Window expired");
    String managerBody =
        NotificationText.bilingual(
            viLabel + " · Lý do: " + reasonText + ". Cần dời lịch hoặc điều phối lại.",
            enLabel + " · Reason: " + reasonText + ". Please reschedule or reassign.");

    notifyInspectionManager(
        inspectionId,
        "FIELD_SESSION_ABORTED",
        title,
        managerBody,
        "/manager/inspections/" + inspectionId,
        deduplicationKey);
  }

  @Transactional
  public void recordInspectionDeclined(UUID inspectionId, UUID inspectorId, String declineReason) {
    if (inspectionId == null) {
      return;
    }
    String inspectorLabel =
        inspectorId != null
            ? userAccess
                .findActiveUser(inspectorId)
                .map(ActiveUser::fullName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("Assigned inspector")
            : "Assigned inspector";
    String viInspectorLabel =
        "Assigned inspector".equals(inspectorLabel)
            ? "Kiểm định viên được phân công"
            : inspectorLabel;
    String viInspectionLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra được phân công");
    String enInspectionLabel = formatInspectionLabel(inspectionId, "the assigned inspection");
    String viReason =
        declineReason != null && !declineReason.isBlank() ? declineReason : "không nêu rõ";
    String enReason =
        declineReason != null && !declineReason.isBlank() ? declineReason : "unspecified";
    String title =
        NotificationText.bilingual(
            "Kiểm định viên đã từ chối lịch bay", "Inspector declined scheduled flight");
    String body =
        NotificationText.bilingual(
            viInspectorLabel
                + " đã từ chối "
                + viInspectionLabel
                + " với lý do: "
                + viReason
                + ". Vui lòng phân công kiểm định viên khác hoặc dời lịch.",
            inspectorLabel
                + " declined "
                + enInspectionLabel
                + " due to: "
                + enReason
                + ". Please reassign another inspector or reschedule.");
    String dedupPrefix =
        "INSPECTION_DECLINED:" + inspectionId + ":" + Instant.now().getEpochSecond();
    notifyInspectionManager(
        inspectionId,
        "INSPECTION_DECLINED",
        title,
        body,
        "/manager/inspections/" + inspectionId,
        dedupPrefix);
  }

  @Transactional
  public void recordInspectionOverdue(UUID inspectionId, UUID inspectorId, Instant plannedEndAt) {
    if (inspectionId == null) {
      return;
    }
    String title = NotificationText.bilingual("Đợt kiểm tra quá hạn", "Inspection overdue");
    String when = plannedEndAt != null ? " (" + formatScheduleTime(plannedEndAt) + ")" : "";
    String viLabel = formatInspectionLabel(inspectionId, "Đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "This inspection");
    String body =
        NotificationText.bilingual(
            viLabel + " đã quá khung giờ" + when + ".", enLabel + " passed window" + when + ".");
    notifyInspectionManager(
        inspectionId,
        "INSPECTION_OVERDUE",
        title,
        body,
        "/manager/inspections/" + inspectionId,
        "INSPECTION_OVERDUE:" + inspectionId);
  }

  @Transactional
  public void recordFieldSessionHung(UUID inspectionId, UUID sessionId, Instant startedAt) {
    if (inspectionId == null || sessionId == null) {
      return;
    }
    String title =
        NotificationText.bilingual(
            "Phiên bay thực địa có dấu hiệu treo", "Field session appears hung");
    String viLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "this inspection");
    String body =
        NotificationText.bilingual(
            "Phiên bay thực địa của "
                + viLabel
                + " vẫn đang IN_PROGRESS quá khung giờ dự kiến. Bạn có thể buộc hủy phiên để điều phối lại.",
            "Field session on "
                + enLabel
                + " remains IN_PROGRESS well past the planned window. You may force-abort to recover dispatch.");
    notifyInspectionManager(
        inspectionId,
        "FIELD_SESSION_HUNG",
        title,
        body,
        "/manager/inspections/" + inspectionId,
        "SESSION_HUNG:" + sessionId);
  }

  @Transactional
  public void recordFieldSessionForceAborted(
      UUID inspectionId, UUID ownerCustomerId, UUID inspectorId, UUID sessionId, String reason) {
    if (inspectionId == null || sessionId == null) {
      return;
    }
    String cleanReason = reason != null ? reason.trim() : "";
    if (inspectorId != null) {
      String key = "SESSION_FORCE_ABORTED:" + sessionId + ":" + inspectorId;
      String title =
          NotificationText.bilingual("Quản lý đã đóng phiên bay", "Session closed by manager");
      String body =
          !cleanReason.isEmpty()
              ? NotificationText.bilingual("Lý do: " + cleanReason, "Reason: " + cleanReason)
              : NotificationText.bilingual(
                  "Phiên bay đã được đóng để điều phối lại.",
                  "Active session closed for dispatch recovery.");
      saveWithDeduplication(
          new Notification(
              inspectorId,
              "FIELD_SESSION_FORCE_ABORTED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/operations/inspections/" + inspectionId,
              key),
          key);
    }
  }

  @Transactional
  public void recordInspectionRescheduled(
      UUID inspectionId, UUID inspectorId, UUID ownerCustomerId, Instant plannedStartAt) {
    if (inspectionId == null) {
      return;
    }
    String dedupPrefix =
        "INSPECTION_RESCHEDULED:" + inspectionId + ":" + Instant.now().getEpochSecond();
    String viLabel = formatInspectionLabel(inspectionId, "Đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "This inspection");
    String title = NotificationText.bilingual("Đã đổi lịch kiểm tra", "Inspection Rescheduled");
    String formattedTime = plannedStartAt != null ? formatScheduleTime(plannedStartAt) : null;
    String body =
        NotificationText.bilingual(
            viLabel
                + " đã được dời lịch"
                + (formattedTime != null ? " sang " + formattedTime : "")
                + ".",
            enLabel
                + " has been rescheduled"
                + (formattedTime != null ? " to start at " + formattedTime : "")
                + ".");
    if (inspectorId != null) {
      String key = dedupPrefix + ":" + inspectorId;
      saveWithDeduplication(
          new Notification(
              inspectorId,
              "INSPECTION_RESCHEDULED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/operations/inspections/" + inspectionId,
              key),
          key);
    }
    if (ownerCustomerId != null) {
      String key = dedupPrefix + ":" + ownerCustomerId;
      saveWithDeduplication(
          new Notification(
              ownerCustomerId,
              "INSPECTION_RESCHEDULED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/client/inspections/" + inspectionId,
              key),
          key);
    }
  }

  @Transactional
  public void recordInspectionAssignmentRevoked(UUID inspectionId, UUID previousInspectorId) {
    recordInspectionAssignmentRevoked(inspectionId, null, previousInspectorId, null, Instant.now());
  }

  @Transactional
  public void recordInspectionAssignmentRevoked(
      UUID inspectionId,
      UUID ownerCustomerId,
      UUID previousInspectorId,
      UUID newInspectorId,
      Instant revokedAt) {
    if (inspectionId == null) {
      return;
    }
    String assetName = resolveAssetName(inspectionId);
    String revokedLabel = assetName != null ? assetName : "This inspection";
    long epoch = revokedAt != null ? revokedAt.getEpochSecond() : Instant.now().getEpochSecond();
    if (previousInspectorId != null) {
      String key = "INSPECTION_REVOKED:" + inspectionId + ":" + previousInspectorId + ":" + epoch;
      String viRevokedLabel = assetName != null ? assetName : "Đợt kiểm tra này";
      saveWithDeduplication(
          new Notification(
              previousInspectorId,
              "INSPECTION_ASSIGNMENT_REVOKED",
              NotificationChannel.IN_APP,
              NotificationText.bilingual(
                  "Đợt kiểm tra đã được điều phối lại", "Inspection Reassigned"),
              NotificationText.bilingual(
                  viRevokedLabel + " đã được điều phối sang kiểm định viên khác.",
                  revokedLabel + " has been reassigned to another inspector."),
              "/operations/inspections",
              key),
          key);
    }
    if (ownerCustomerId != null) {
      String newInspectorLabel =
          newInspectorId != null
              ? userAccess
                  .findActiveUser(newInspectorId)
                  .map(ActiveUser::fullName)
                  .map(name -> NotificationText.safeOrFallback(name, null))
                  .filter(name -> !name.isBlank())
                  .orElse(null)
              : null;
      String customerKey =
          "INSPECTION_REASSIGNED:" + inspectionId + ":" + ownerCustomerId + ":" + epoch;
      String title =
          NotificationText.bilingual(
              "Quản lý đã đổi Kiểm định viên", "Inspector reassigned by manager");
      String viTarget = assetName != null ? assetName : "đợt kiểm tra này";
      String enTarget = assetName != null ? assetName : "this inspection";
      String body =
          newInspectorLabel != null
              ? NotificationText.bilingual(
                  "Quản lý đã chuyển phân công "
                      + viTarget
                      + " sang Kiểm định viên "
                      + newInspectorLabel
                      + ".",
                  "The manager reassigned " + enTarget + " to inspector " + newInspectorLabel + ".")
              : NotificationText.bilingual(
                  "Quản lý đã thay đổi Kiểm định viên phụ trách " + viTarget + ".",
                  "The manager changed the assigned inspector for " + enTarget + ".");
      saveWithDeduplication(
          new Notification(
              ownerCustomerId,
              "INSPECTION_REASSIGNED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/client/inspections/" + inspectionId,
              customerKey),
          customerKey);
    }
  }

  @Transactional
  public void recordAssignmentAcceptanceTimeout(
      UUID inspectionId,
      UUID inspectorId,
      UUID requestId,
      UUID assignedManagerId,
      int timeoutHours,
      Instant timedOutAt) {
    if (inspectionId == null) {
      return;
    }
    String inspectorLabel =
        inspectorId != null
            ? userAccess
                .findActiveUser(inspectorId)
                .map(ActiveUser::fullName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("Assigned inspector")
            : "Assigned inspector";
    String viInspectorLabel =
        "Assigned inspector".equals(inspectorLabel)
            ? "Kiểm định viên được phân công"
            : inspectorLabel;
    String viInspectionLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enInspectionLabel = formatInspectionLabel(inspectionId, "this inspection");
    String viHourLabel = timeoutHours + " giờ";
    String hourLabel = timeoutHours == 1 ? "1 hour" : timeoutHours + " hours";
    String targetPath =
        requestId != null
            ? "/manager/contracts?requestId=" + requestId
            : "/manager/inspections/" + inspectionId;
    long epoch = timedOutAt != null ? timedOutAt.getEpochSecond() : Instant.now().getEpochSecond();
    String managerKeyPrefix = "ASSIGNMENT_TIMEOUT:" + inspectionId + ":" + epoch;
    String title =
        NotificationText.bilingual(
            "Quá hạn xác nhận phân công kiểm định viên", "Inspector assignment timed out");
    String managerBody =
        NotificationText.bilingual(
            viInspectorLabel
                + " không xác nhận nhiệm vụ trong vòng "
                + viHourLabel
                + ". Phân công đã tự động hủy; vui lòng chọn kiểm định viên khác.",
            inspectorLabel
                + " did not accept the assignment within "
                + hourLabel
                + ". The assignment has been automatically cancelled; please assign another inspector.");
    if (assignedManagerId != null) {
      String key = managerKeyPrefix + ":" + assignedManagerId;
      saveWithDeduplication(
          new Notification(
              assignedManagerId,
              "INSPECTION_ASSIGNMENT_TIMEOUT",
              NotificationChannel.IN_APP,
              title,
              managerBody,
              targetPath,
              key),
          key);
    } else {
      notifyActiveManagers(
          "INSPECTION_ASSIGNMENT_TIMEOUT", title, managerBody, targetPath, managerKeyPrefix);
    }
    if (inspectorId != null) {
      String inspectorKey = managerKeyPrefix + ":inspector:" + inspectorId;
      saveWithDeduplication(
          new Notification(
              inspectorId,
              "INSPECTION_ASSIGNMENT_TIMEOUT",
              NotificationChannel.IN_APP,
              NotificationText.bilingual("Phân công đã hết hạn", "Assignment expired"),
              NotificationText.bilingual(
                  "Phân công cho "
                      + viInspectionLabel
                      + " đã tự động hủy do không xác nhận trong vòng "
                      + viHourLabel
                      + ".",
                  "Assignment for "
                      + enInspectionLabel
                      + " was automatically cancelled because it was not accepted within "
                      + hourLabel
                      + "."),
              "/operations/inspections",
              inspectorKey),
          inspectorKey);
    }
  }

  @Transactional
  public void recordFlightPermitSubmitted(
      UUID inspectionId, String permitNumber, String issuingAuthority, Instant submittedAt) {
    // Routine Step 1 self-attested Flight Permit uploads stay in the audit trail without notifying
    // Managers.
    log.debug(
        "Skipping manager bell notification for routine flight permit upload on inspection {}",
        inspectionId);
  }

  @Transactional
  public void recordReportSubmitted(
      UUID inspectionId,
      UUID reportVersionId,
      int versionNo,
      UUID submittedByUserId,
      Instant submittedAt) {
    if (inspectionId == null || reportVersionId == null) {
      log.warn("Skipping report submitted notification: required identifiers missing");
      return;
    }
    // Keep sub-second precision for a genuine return and resubmission of the same version.
    String submission = submittedAt == null ? "unknown" : submittedAt.toString();
    String deduplicationPrefix = "REPORT_SUBMITTED:" + reportVersionId + ":" + submission;
    String submitterName =
        submittedByUserId != null
            ? userAccess
                .findActiveUser(submittedByUserId)
                .map(ActiveUser::fullName)
                .filter(name -> name != null && !name.isBlank())
                .orElse(null)
            : null;
    String viLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "this inspection");
    String title =
        NotificationText.bilingual("Báo cáo mới chờ thẩm định", "Report submitted for review");
    String body =
        submitterName != null
            ? NotificationText.bilingual(
                "Báo cáo phiên bản "
                    + versionNo
                    + " của "
                    + viLabel
                    + " đã được "
                    + submitterName
                    + " gửi lên và đang chờ thẩm định.",
                "Report version "
                    + versionNo
                    + " for "
                    + enLabel
                    + " was submitted by "
                    + submitterName
                    + " and is awaiting review.")
            : NotificationText.bilingual(
                "Báo cáo phiên bản " + versionNo + " của " + viLabel + " đang chờ thẩm định.",
                "Report version " + versionNo + " for " + enLabel + " is awaiting review.");

    for (ActiveUser reviewer : activeReviewers()) {
      if (reviewer.id() == null
          || (submittedByUserId != null && submittedByUserId.equals(reviewer.id()))) {
        continue;
      }
      String targetPath =
          reviewer.hasRole("ADMIN")
              ? "/admin/inspections/" + inspectionId + "/review"
              : "/manager/inspections/" + inspectionId + "/review";
      // Older deliveries used whole seconds. A pending event replayed after upgrade
      // must also respect a notification the reviewer has already received.
      if (submittedAt != null
          && notificationRepository.existsByDeduplicationKey(
              "REPORT_SUBMITTED:"
                  + reportVersionId
                  + ":"
                  + submittedAt.getEpochSecond()
                  + ":"
                  + reviewer.id())) {
        continue;
      }
      String key = deduplicationPrefix + ":" + reviewer.id();
      notificationRepository.insertIfAbsent(
          new Notification(
              reviewer.id(),
              "REPORT_SUBMITTED",
              NotificationChannel.IN_APP,
              title,
              body,
              targetPath,
              key));
    }
  }

  @Transactional
  public void recordReportReturned(
      UUID inspectionId,
      UUID reportVersionId,
      int versionNo,
      UUID inspectorId,
      String reason,
      Instant returnedAt) {
    if (inspectionId == null || reportVersionId == null || inspectorId == null) {
      log.warn("Skipping report returned notification: required identifiers missing");
      return;
    }
    ActiveUser recipient = userAccess.findActiveUser(inspectorId).orElse(null);
    if (recipient == null || !recipient.hasRole("INSPECTOR")) {
      log.warn(
          "Cannot record report returned notification: inspector {} is not active", inspectorId);
      return;
    }
    long epoch = returnedAt != null ? returnedAt.getEpochSecond() : Instant.now().getEpochSecond();
    String viReasonText =
        reason != null && !reason.isBlank() ? reason : "Người thẩm định yêu cầu chỉnh sửa.";
    String enReasonText =
        reason != null && !reason.isBlank() ? reason : "Revision requested by the reviewer.";
    String viLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "this inspection");
    String title =
        NotificationText.bilingual(
            "Báo cáo bị trả về để chỉnh sửa", "Report returned for revision");
    String body =
        NotificationText.bilingual(
            "Báo cáo phiên bản "
                + versionNo
                + " của "
                + viLabel
                + " đã bị trả lại: "
                + viReasonText,
            "Report version " + versionNo + " for " + enLabel + " was returned: " + enReasonText);
    String key = "REPORT_RETURNED:" + reportVersionId + ":" + epoch + ":" + inspectorId;
    saveWithDeduplication(
        new Notification(
            inspectorId,
            "REPORT_RETURNED",
            NotificationChannel.IN_APP,
            title,
            body,
            "/operations/inspections/" + inspectionId + "/report",
            key),
        key);
  }

  @Transactional
  public void recordReportPublished(UUID inspectionId, UUID reportVersionId, UUID ownerCustomerId) {
    if (inspectionId == null || reportVersionId == null || ownerCustomerId == null) {
      log.warn("Skipping report published notification: required identifiers missing");
      return;
    }
    ActiveUser recipient = userAccess.findActiveUser(ownerCustomerId).orElse(null);
    if (recipient == null || !recipient.hasRole("CUSTOMER")) {
      log.warn(
          "Cannot record report published notification: customer {} is not active",
          ownerCustomerId);
      return;
    }
    String viLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "this inspection");
    String title =
        NotificationText.bilingual("Báo cáo kiểm định đã phát hành", "Inspection report published");
    String body =
        NotificationText.bilingual(
            "Báo cáo kiểm định cho "
                + viLabel
                + " đã được phát hành. Vui lòng xem và chấp nhận để bắt đầu thời hạn thanh toán.",
            "The inspection report for "
                + enLabel
                + " has been published. Review and accept it to start the payment window.");
    String key = "REPORT_PUBLISHED:" + reportVersionId + ":" + ownerCustomerId;
    saveWithDeduplication(
        new Notification(
            ownerCustomerId,
            "REPORT_PUBLISHED",
            NotificationChannel.IN_APP,
            title,
            body,
            "/client/inspections/" + inspectionId + "/review",
            key),
        key);
  }

  @Transactional
  public void recordPaymentSettled(
      UUID occurrenceId,
      UUID inspectionId,
      UUID inspectorId,
      String paymentReference,
      BigDecimal amount,
      String paymentMethod,
      Instant settledAt) {
    recordPaymentSettled(
        occurrenceId,
        inspectionId,
        inspectorId,
        paymentReference,
        amount,
        paymentMethod,
        settledAt,
        BigDecimal.ZERO);
  }

  @Transactional
  public void recordPaymentSettled(
      UUID occurrenceId,
      UUID inspectionId,
      UUID inspectorId,
      String paymentReference,
      BigDecimal amount,
      String paymentMethod,
      Instant settledAt,
      BigDecimal recoveredAdvanceAmount) {
    if (occurrenceId == null) {
      log.warn("Skipping payment settled notification: occurrence identifier missing");
      return;
    }
    long epoch = settledAt != null ? settledAt.getEpochSecond() : Instant.now().getEpochSecond();
    boolean hasRecoveredAdvance =
        recoveredAdvanceAmount != null && recoveredAdvanceAmount.signum() > 0;
    String viSubject = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enSubject = formatInspectionLabel(inspectionId, "this inspection");
    String viAmountText =
        amount != null ? NotificationText.formatAmount(amount, "VND") : "số tiền theo thỏa thuận";
    String enAmountText =
        amount != null ? NotificationText.formatAmount(amount, "VND") : "the agreed amount";
    String viMethodText =
        paymentMethod != null && !paymentMethod.isBlank() ? paymentMethod : "xác nhận thủ công";
    String enMethodText =
        paymentMethod != null && !paymentMethod.isBlank() ? paymentMethod : "manual confirmation";
    String viBaseBody =
        "Thanh toán cho "
            + viSubject
            + " đã hoàn tất qua "
            + viMethodText
            + " ("
            + viAmountText
            + ")"
            + (paymentReference != null && !paymentReference.isBlank()
                ? ", mã tham chiếu " + paymentReference
                : "")
            + ".";
    String enBaseBody =
        "Payment for "
            + enSubject
            + " was settled via "
            + enMethodText
            + " ("
            + enAmountText
            + ")"
            + (paymentReference != null && !paymentReference.isBlank()
                ? ", reference " + paymentReference
                : "")
            + ".";
    String body = NotificationText.bilingual(viBaseBody, enBaseBody);
    String managerBody = body;
    if (hasRecoveredAdvance) {
      String recoveredText = NotificationText.formatAmount(recoveredAdvanceAmount, "VND");
      managerBody =
          NotificationText.bilingual(
              viBaseBody
                  + " Khoản tạm ứng "
                  + recoveredText
                  + " cho Inspector đã được thu hồi tự động (không cần chi trả thêm).",
              enBaseBody
                  + " Platform advance of "
                  + recoveredText
                  + " paid to the Inspector has been automatically recovered (no additional payout required).");
    }
    String title = NotificationText.bilingual("Đã hoàn tất thanh toán", "Payment settled");

    Map<UUID, String> managerRecipients = new LinkedHashMap<>();
    for (ActiveUser manager : userAccess.listActiveManagers()) {
      if (manager.id() != null) {
        managerRecipients.put(
            manager.id(),
            inspectionId != null
                ? "/manager/inspections/" + inspectionId + "/settlement"
                : "/manager/contracts");
      }
    }
    for (Map.Entry<UUID, String> recipient : managerRecipients.entrySet()) {
      String key = "PAYMENT_SETTLED:" + occurrenceId + ":" + epoch + ":" + recipient.getKey();
      saveWithDeduplication(
          new Notification(
              recipient.getKey(),
              "PAYMENT_SETTLED",
              NotificationChannel.IN_APP,
              title,
              managerBody,
              recipient.getValue(),
              key),
          key);
    }

    if (inspectorId != null && !managerRecipients.containsKey(inspectorId)) {
      ActiveUser inspector = userAccess.findActiveUser(inspectorId).orElse(null);
      if (inspector != null && inspector.hasRole("INSPECTOR")) {
        String targetPath =
            inspectionId != null
                ? "/operations/inspections/" + inspectionId
                : "/operations/inspections";
        String key = "PAYMENT_SETTLED:" + occurrenceId + ":" + epoch + ":" + inspectorId;
        saveWithDeduplication(
            new Notification(
                inspectorId,
                "PAYMENT_SETTLED",
                NotificationChannel.IN_APP,
                title,
                body,
                targetPath,
                key),
            key);
      }
    }

    if (hasRecoveredAdvance) {
      String recoveredText = NotificationText.formatAmount(recoveredAdvanceAmount, "VND");
      String adminTitle =
          NotificationText.bilingual(
              "Đã thu hồi khoản tạm ứng Inspector", "Inspector advance payout recovered");
      String adminBody =
          NotificationText.bilingual(
              "Customer đã thanh toán cho "
                  + viSubject
                  + " ("
                  + viAmountText
                  + "). Khoản tạm ứng "
                  + recoveredText
                  + " của nền tảng đã được thu hồi hoàn tất.",
              "Customer settled payment for "
                  + enSubject
                  + " ("
                  + enAmountText
                  + "). The platform advance of "
                  + recoveredText
                  + " has been fully recovered.");
      for (ActiveUser admin : userAccess.listActiveAdmins()) {
        if (admin.id() == null) {
          continue;
        }
        String key = "ADVANCE_RECOVERED:" + occurrenceId + ":" + epoch + ":" + admin.id();
        saveWithDeduplication(
            new Notification(
                admin.id(),
                "ADVANCE_RECOVERED",
                NotificationChannel.IN_APP,
                adminTitle,
                adminBody,
                "/admin/finance-history?tab=payouts&occurrence=" + occurrenceId,
                key),
            key);
      }
    }
  }

  @Transactional
  public void recordServiceRequestCreated(
      UUID requestId, String description, LocalDate requestedFrom) {
    if (requestId == null) {
      log.warn("Skipping service request created notification: request identifier missing");
      return;
    }
    String viLabel =
        description != null && !description.isBlank() ? description : "Một yêu cầu dịch vụ mới";
    String enLabel =
        description != null && !description.isBlank() ? description : "A new service request";
    String viDate = requestedFrom != null ? " cho ngày " + requestedFrom : "";
    String enDate = requestedFrom != null ? " for " + requestedFrom : "";
    notifyActiveManagers(
        "SERVICE_REQUEST_CREATED",
        NotificationText.bilingual("Yêu cầu dịch vụ mới", "New service request"),
        NotificationText.bilingual(
            viLabel + viDate + " đang chờ Quản lý tiếp nhận.",
            enLabel + enDate + " is awaiting Manager assignment."),
        "/manager/contracts?requestId=" + requestId,
        "SERVICE_REQUEST_CREATED:" + requestId);
  }

  @Transactional
  public void recordInspectorRated(
      UUID ratingId,
      UUID inspectionId,
      UUID inspectorId,
      String raterRole,
      int overallScore,
      boolean updated,
      Instant occurredAt) {
    if (ratingId == null || inspectionId == null || inspectorId == null) {
      return;
    }
    String viRoleLabel = "MANAGER".equalsIgnoreCase(raterRole) ? "Quản lý" : "Khách hàng";
    String enRoleLabel = "MANAGER".equalsIgnoreCase(raterRole) ? "Manager" : "Customer";
    String title =
        updated
            ? NotificationText.bilingual(
                "Đã cập nhật đánh giá kiểm định viên", "Inspector rating updated")
            : NotificationText.bilingual(
                "Bạn vừa nhận được đánh giá mới", "New inspector rating received");
    String assetName = resolveAssetName(inspectionId);
    String body =
        NotificationText.bilingual(
            viRoleLabel
                + (updated ? " đã cập nhật đánh giá lên " : " đã đánh giá hiệu suất của bạn ")
                + overallScore
                + "/5 sao"
                + (assetName != null ? " (" + assetName + ")" : "")
                + ".",
            enRoleLabel
                + (updated ? " updated their rating to " : " rated your inspection performance ")
                + overallScore
                + "/5 stars"
                + (assetName != null ? " (" + assetName + ")" : "")
                + ".");
    long epoch = occurredAt != null ? occurredAt.getEpochSecond() : Instant.now().getEpochSecond();
    String key =
        "INSPECTOR_RATED:"
            + ratingId
            + ":"
            + (updated ? "UPDATE:" + epoch : "CREATE")
            + ":"
            + inspectorId;
    saveWithDeduplication(
        new Notification(
            inspectorId,
            "INSPECTOR_RATED",
            NotificationChannel.IN_APP,
            title,
            body,
            "/operations/dashboard?tab=ratings",
            key),
        key);
  }

  @Transactional
  public void recordInspectionAccepted(
      UUID inspectionId, UUID ownerCustomerId, UUID inspectorId, Instant acceptedAt) {
    if (inspectionId == null) {
      return;
    }
    long epoch = acceptedAt != null ? acceptedAt.getEpochSecond() : Instant.now().getEpochSecond();
    String inspectorLabel =
        inspectorId != null
            ? userAccess
                .findActiveUser(inspectorId)
                .map(ActiveUser::fullName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("Inspector")
            : "Inspector";
    String title =
        NotificationText.bilingual(
            "Kiểm định viên đã xác nhận nhiệm vụ bay", "Inspector accepted mission assignment");
    String viLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "this inspection");
    String body =
        NotificationText.bilingual(
            inspectorLabel + " đã xác nhận nhận nhiệm vụ " + viLabel + ".",
            inspectorLabel + " accepted mission assignment for " + enLabel + ".");
    String prefix = "INSPECTION_ACCEPTED:" + inspectionId + ":" + epoch;
    if (ownerCustomerId != null) {
      String key = prefix + ":" + ownerCustomerId;
      saveWithDeduplication(
          new Notification(
              ownerCustomerId,
              "INSPECTION_ACCEPTED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/client/inspections/" + inspectionId,
              key),
          key);
    }
    notifyInspectionManager(
        inspectionId,
        "INSPECTION_ACCEPTED",
        title,
        body,
        "/manager/inspections/" + inspectionId,
        prefix);
  }

  @Transactional
  public void recordInspectionCancelled(
      UUID inspectionId,
      UUID ownerCustomerId,
      UUID inspectorId,
      String reason,
      Instant cancelledAt) {
    if (inspectionId == null) {
      return;
    }
    long epoch =
        cancelledAt != null ? cancelledAt.getEpochSecond() : Instant.now().getEpochSecond();
    String viLabel = formatInspectionLabel(inspectionId, "Đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "This inspection");
    String reasonText = stripTrailingPeriod(NotificationText.safeOrFallback(reason, ""));
    String title = NotificationText.bilingual("Đợt kiểm tra đã bị hủy", "Inspection cancelled");
    String body =
        NotificationText.bilingual(
            viLabel
                + " đã bị hủy"
                + (reasonText.isEmpty() ? "." : " với lý do: " + reasonText + "."),
            enLabel + " was cancelled" + (reasonText.isEmpty() ? "." : ": " + reasonText + "."));
    String prefix = "INSPECTION_CANCELLED:" + inspectionId + ":" + epoch;
    if (inspectorId != null) {
      String key = prefix + ":" + inspectorId;
      saveWithDeduplication(
          new Notification(
              inspectorId,
              "INSPECTION_CANCELLED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/operations/inspections",
              key),
          key);
    }
    if (ownerCustomerId != null) {
      String key = prefix + ":" + ownerCustomerId;
      saveWithDeduplication(
          new Notification(
              ownerCustomerId,
              "INSPECTION_CANCELLED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/client/inspections/" + inspectionId,
              key),
          key);
    }
  }

  @Transactional
  public void recordFieldSessionCompleted(
      UUID inspectionId,
      UUID sessionId,
      UUID ownerCustomerId,
      String missionTitle,
      Instant endedAt) {
    if (inspectionId == null || sessionId == null) {
      return;
    }
    String viLabel =
        NotificationText.safeOrFallback(
            missionTitle, formatInspectionLabel(inspectionId, "đợt kiểm tra này"));
    String enLabel =
        NotificationText.safeOrFallback(
            missionTitle, formatInspectionLabel(inspectionId, "this inspection"));
    String title =
        NotificationText.bilingual(
            "Phiên bay thực địa đã hoàn tất", "Field flight session completed");
    String body =
        NotificationText.bilingual(
            "Phiên bay thực địa cho \""
                + viLabel
                + "\" đã hoàn thành. Dữ liệu ảnh/video đang được tổng hợp để lập báo cáo.",
            "The field flight session for \""
                + enLabel
                + "\" has finished. Captured evidence is being compiled for reporting.");
    String prefix = "FIELD_SESSION_COMPLETED:" + sessionId;
    if (ownerCustomerId != null) {
      String key = prefix + ":" + ownerCustomerId;
      saveWithDeduplication(
          new Notification(
              ownerCustomerId,
              "FIELD_SESSION_COMPLETED",
              NotificationChannel.IN_APP,
              title,
              body,
              "/client/inspections/" + inspectionId,
              key),
          key);
    }
    notifyInspectionManager(
        inspectionId,
        "FIELD_SESSION_COMPLETED",
        title,
        body,
        "/manager/inspections/" + inspectionId,
        prefix);
  }

  @Transactional
  public void recordReportApprovedForPayout(
      UUID inspectionId,
      UUID reportVersionId,
      int versionNo,
      UUID inspectorId,
      Instant approvedAt) {
    if (inspectionId == null || reportVersionId == null) {
      return;
    }
    long epoch = approvedAt != null ? approvedAt.getEpochSecond() : Instant.now().getEpochSecond();
    String viLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "this inspection");
    if (inspectorId != null) {
      String key = "REPORT_APPROVED_PAYOUT:" + reportVersionId + ":" + inspectorId;
      saveWithDeduplication(
          new Notification(
              inspectorId,
              "REPORT_APPROVED_PAYOUT_ELIGIBLE",
              NotificationChannel.IN_APP,
              NotificationText.bilingual(
                  "Báo cáo đã được duyệt — đủ điều kiện chi trả",
                  "Report approved — payout unlocked"),
              NotificationText.bilingual(
                  "Báo cáo phiên bản "
                      + versionNo
                      + " cho "
                      + viLabel
                      + " đã được phê duyệt. Khoản chi trả của bạn đang chờ Quản lý giải ngân trước khi phát hành tới khách hàng.",
                  "Report version "
                      + versionNo
                      + " for "
                      + enLabel
                      + " was approved. Your payout is now unlocked for settlement prior to customer publication."),
              "/operations/finance-history",
              key),
          key);
    }
    notifyActiveManagers(
        "REPORT_APPROVED_PAYOUT_ELIGIBLE",
        NotificationText.bilingual(
            "Báo cáo đã duyệt — cần chi trả Inspector trước khi xuất bản",
            "Report approved — settle inspector payout to publish"),
        NotificationText.bilingual(
            "Báo cáo phiên bản "
                + versionNo
                + " cho "
                + viLabel
                + " đã được duyệt. Vui lòng hoàn tất chi trả cho Inspector để mở khóa phát hành báo cáo.",
            "Report version "
                + versionNo
                + " for "
                + enLabel
                + " is approved. Settle the inspector payout to unlock publishing to the customer."),
        "/manager/inspections/" + inspectionId + "/payout",
        "REPORT_APPROVED_PAYOUT_MGR:" + reportVersionId + ":" + epoch);
  }

  @Transactional
  public void recordReportWithdrawn(
      UUID inspectionId, UUID reportVersionId, int versionNo, Instant withdrawnAt) {
    if (inspectionId == null || reportVersionId == null) {
      return;
    }
    long epoch =
        withdrawnAt != null ? withdrawnAt.getEpochSecond() : Instant.now().getEpochSecond();
    String prefix = "REPORT_WITHDRAWN:" + reportVersionId + ":" + epoch;
    String viLabel = formatInspectionLabel(inspectionId, "đợt kiểm tra này");
    String enLabel = formatInspectionLabel(inspectionId, "this inspection");
    String title =
        NotificationText.bilingual(
            "Inspector đã rút lại báo cáo chờ duyệt", "Submitted report withdrawn by inspector");
    String body =
        NotificationText.bilingual(
            "Báo cáo phiên bản "
                + versionNo
                + " của "
                + viLabel
                + " đã được kiểm định viên rút lại để chỉnh sửa trước khi thẩm định.",
            "Report version "
                + versionNo
                + " for "
                + enLabel
                + " was withdrawn by the inspector for revision before review.");
    for (ActiveUser reviewer : activeReviewers()) {
      if (reviewer.id() == null) continue;
      String targetPath =
          reviewer.hasRole("ADMIN")
              ? "/admin/inspections/" + inspectionId + "/review"
              : "/manager/inspections/" + inspectionId + "/review";
      String key = prefix + ":" + reviewer.id();
      saveWithDeduplication(
          new Notification(
              reviewer.id(),
              "REPORT_WITHDRAWN",
              NotificationChannel.IN_APP,
              title,
              body,
              targetPath,
              key),
          key);
    }
  }

  @Transactional
  public void recordReportClarificationRequested(
      UUID inspectionId,
      UUID reportVersionId,
      int versionNo,
      String reason,
      int clarificationCount,
      Instant requestedAt) {
    if (inspectionId == null || reportVersionId == null) {
      return;
    }
    long epoch =
        requestedAt != null ? requestedAt.getEpochSecond() : Instant.now().getEpochSecond();
    String reasonText = NotificationText.safeOrFallback(reason, "Clarification requested");
    String assetName = resolveAssetName(inspectionId);
    String assetParen = assetName != null ? " (" + assetName + ")" : "";
    String title =
        NotificationText.bilingual(
            "Khách hàng yêu cầu làm rõ báo cáo", "Customer requested report clarification");
    String body =
        NotificationText.bilingual(
            "Khách hàng đã gửi yêu cầu làm rõ (lần "
                + clarificationCount
                + "/2) cho báo cáo phiên bản "
                + versionNo
                + assetParen
                + ": "
                + reasonText,
            "The customer requested clarification ("
                + clarificationCount
                + "/2) on report version "
                + versionNo
                + assetParen
                + ": "
                + reasonText);
    notifyActiveManagers(
        "REPORT_CLARIFICATION_REQUESTED",
        title,
        body,
        "/manager/inspections/" + inspectionId + "/review",
        "REPORT_CLARIFICATION:" + reportVersionId + ":" + epoch);
  }

  @Transactional
  public void recordVideoProcessingFinished(
      UUID evidenceId,
      UUID inspectionId,
      UUID inspectorId,
      String fileName,
      boolean success,
      String errorMessage,
      Instant finishedAt) {
    if (evidenceId == null || inspectionId == null || inspectorId == null) {
      return;
    }
    long epoch = finishedAt != null ? finishedAt.getEpochSecond() : Instant.now().getEpochSecond();
    String safeFile = NotificationText.safeOrFallback(fileName, "video.mp4");
    String eventType = success ? "VIDEO_PROCESSING_READY" : "VIDEO_PROCESSING_FAILED";
    String title =
        success
            ? NotificationText.bilingual(
                "Video thực địa đã xử lý xong", "Inspection video processing complete")
            : NotificationText.bilingual(
                "Xử lý video thực địa thất bại", "Inspection video processing failed");
    String err = NotificationText.safeOrFallback(errorMessage, "Transcode error");
    String body =
        success
            ? NotificationText.bilingual(
                "Video \"" + safeFile + "\" đã chuyển mã 1080p xong và sẵn sàng quét AI.",
                "Video \"" + safeFile + "\" finished 1080p transcoding and is ready for AI scan.")
            : NotificationText.bilingual(
                "Không thể xử lý video \""
                    + safeFile
                    + "\": "
                    + err
                    + ". Vui lòng thử lại hoặc tải lên tệp khác.",
                "Failed to process video \""
                    + safeFile
                    + "\": "
                    + err
                    + ". Please retry or upload another file.");
    String key = eventType + ":" + evidenceId + ":" + epoch + ":" + inspectorId;
    saveWithDeduplication(
        new Notification(
            inspectorId,
            eventType,
            NotificationChannel.IN_APP,
            title,
            body,
            "/operations/inspections/" + inspectionId + "/evidence",
            key),
        key);
  }

  @Transactional
  public void recordAirspaceProximityAlert(
      UUID inspectionId,
      UUID sessionId,
      UUID inspectorId,
      String zoneCode,
      String zoneName,
      String severity,
      BigDecimal distanceMeters,
      String detectionSource,
      Instant detectedAt) {
    if (inspectionId == null || sessionId == null || severity == null) {
      return;
    }
    if (!"NO_FLY_BREACH".equals(severity) && !"PROXIMITY_50M".equals(severity)) {
      return;
    }
    boolean breach = "NO_FLY_BREACH".equals(severity);
    String safeZone = zoneName != null ? zoneName : (zoneCode != null ? zoneCode : "No-Fly Zone");
    String distText =
        distanceMeters != null ? distanceMeters.stripTrailingZeros().toPlainString() + "m" : "0m";
    String title =
        breach
            ? NotificationText.bilingual(
                "Cảnh báo xâm nhập vùng cấm bay", "No-Fly Zone Breach Alert")
            : NotificationText.bilingual(
                "Cảnh báo tiếp cận vùng cấm bay <= 50m", "No-Fly Zone Proximity <= 50m");
    String body =
        breach
            ? NotificationText.bilingual(
                "Drone vượt vào vùng cấm bay " + safeZone + ".",
                "Drone entered No-Fly Zone " + safeZone + ".")
            : NotificationText.bilingual(
                "Drone cách ranh " + safeZone + " " + distText + ".",
                "Drone within " + distText + " of " + safeZone + ".");
    String dedupePrefix =
        "AIRSPACE_ALERT:"
            + sessionId
            + ":"
            + (zoneCode != null ? zoneCode : "ZONE")
            + ":"
            + severity;

    if (inspectorId != null) {
      String key = dedupePrefix + ":inspector:" + inspectorId;
      saveWithDeduplication(
          new Notification(
              inspectorId,
              "AIRSPACE_PROXIMITY_ALERT",
              NotificationChannel.IN_APP,
              title,
              body,
              "/operations/inspections/" + inspectionId + "/field-session",
              key),
          key);
    }

    notifyInspectionManager(
        inspectionId,
        "AIRSPACE_PROXIMITY_ALERT",
        title,
        body,
        "/manager/inspections/" + inspectionId + "/audit",
        dedupePrefix + ":manager");

    for (ActiveUser admin : userAccess.listActiveAdmins()) {
      if (admin.id() == null) {
        continue;
      }
      String key = dedupePrefix + ":admin:" + admin.id();
      saveWithDeduplication(
          new Notification(
              admin.id(),
              "AIRSPACE_PROXIMITY_ALERT",
              NotificationChannel.IN_APP,
              title,
              body,
              "/admin/inspections/" + inspectionId + "/audit",
              key),
          key);
    }
  }

  private List<ActiveUser> activeReviewers() {
    Map<UUID, ActiveUser> reviewers = new LinkedHashMap<>();
    for (ActiveUser manager : userAccess.listActiveManagers()) {
      if (manager.id() != null) {
        reviewers.putIfAbsent(manager.id(), manager);
      }
    }
    for (ActiveUser admin : userAccess.listActiveAdmins()) {
      if (admin.id() != null) {
        reviewers.putIfAbsent(admin.id(), admin);
      }
    }
    return List.copyOf(reviewers.values());
  }

  private void notifyInspectionManager(
      UUID inspectionId,
      String type,
      String title,
      String body,
      String targetPath,
      String deduplicationPrefix) {
    UUID assignedManagerId =
        contractSyncPort
            .flatMap(port -> port.findLinkedRequestInfo(inspectionId))
            .map(InspectionContractSyncPort.LinkedRequestInfo::assignedManagerId)
            .orElse(null);
    if (assignedManagerId != null) {
      ActiveUser manager = userAccess.findActiveUser(assignedManagerId).orElse(null);
      if (manager != null && manager.hasRole("MANAGER")) {
        String key = deduplicationPrefix + ":" + assignedManagerId;
        saveWithDeduplication(
            new Notification(
                assignedManagerId, type, NotificationChannel.IN_APP, title, body, targetPath, key),
            key);
        return;
      }
    }
    notifyActiveManagers(type, title, body, targetPath, deduplicationPrefix);
  }

  private void notifyActiveManagers(
      String type, String title, String body, String targetPath, String deduplicationPrefix) {
    List<ActiveUser> managers = userAccess.listActiveManagers();
    for (ActiveUser manager : managers) {
      if (manager.id() == null) {
        continue;
      }
      String key = deduplicationPrefix + ":" + manager.id();
      saveWithDeduplication(
          new Notification(
              manager.id(), type, NotificationChannel.IN_APP, title, body, targetPath, key),
          key);
    }
  }

  private String resolveAssetName(UUID inspectionId) {
    return NotificationText.resolveInspectionAssetName(
        inspectionId, inspectionLabelLookup, contractSyncPort);
  }

  private String formatInspectionLabel(UUID inspectionId, String fallback) {
    String assetName = resolveAssetName(inspectionId);
    return assetName != null ? assetName : fallback;
  }

  private static String formatScheduleTime(Instant instant) {
    return instant.atZone(DISPLAY_ZONE).format(LOCAL_SCHEDULE_FORMAT) + " (UTC+7)";
  }

  private static String stripTrailingPeriod(String text) {
    if (text == null) {
      return "";
    }
    return text.replaceAll("\\.+$", "").trim();
  }

  private void saveWithDeduplication(Notification notification, String deduplicationKey) {
    try {
      notificationRepository.saveAndFlush(notification);
    } catch (DataIntegrityViolationException ex) {
      log.info("Duplicate notification ignored by constraint on key {}", deduplicationKey);
    }
  }
}
