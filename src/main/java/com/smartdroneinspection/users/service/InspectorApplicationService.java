package com.smartdroneinspection.users.service;

import com.smartdroneinspection.shared.exception.AuthException;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.users.api.dto.request.InspectorApplicationSubmissionRequest;
import com.smartdroneinspection.users.api.dto.response.InspectorApplicationResponse;
import com.smartdroneinspection.users.api.dto.response.UserResponse;
import com.smartdroneinspection.users.domain.InspectorApplication;
import com.smartdroneinspection.users.domain.InspectorProfile;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.InspectorApplicationRepository;
import com.smartdroneinspection.users.repository.InspectorProfileRepository;
import com.smartdroneinspection.users.repository.UserRepository;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class InspectorApplicationService {

  private final InspectorApplicationRepository applications;
  private final UserRepository users;
  private final InspectorProfileRepository profiles;
  private final PilotLicenseClassService licenseClasses;
  private final RegistrationOtpService registrationOtp;
  private final SecurityAuditService audit;
  private final InspectorPartnerLicenseDocumentService documents;
  private final ObjectProvider<EvidenceObjectStore> objectStore;
  private final ApplicationEventPublisher events;
  private final ObjectProvider<JavaMailSender> mailSender;
  private final LoginOtpProperties mailProperties;
  private final PasswordEncoder passwords;
  private final PasswordPolicy passwordPolicy;
  private final InspectorProfileService inspectorProfileService;

  public InspectorApplicationService(
      InspectorApplicationRepository applications,
      UserRepository users,
      InspectorProfileRepository profiles,
      PilotLicenseClassService licenseClasses,
      RegistrationOtpService registrationOtp,
      SecurityAuditService audit,
      InspectorPartnerLicenseDocumentService documents,
      ObjectProvider<EvidenceObjectStore> objectStore,
      ApplicationEventPublisher events,
      ObjectProvider<JavaMailSender> mailSender,
      LoginOtpProperties mailProperties,
      PasswordEncoder passwords,
      PasswordPolicy passwordPolicy,
      InspectorProfileService inspectorProfileService) {
    this.applications = applications;
    this.users = users;
    this.profiles = profiles;
    this.licenseClasses = licenseClasses;
    this.registrationOtp = registrationOtp;
    this.audit = audit;
    this.documents = documents;
    this.objectStore = objectStore;
    this.events = events;
    this.mailSender = mailSender;
    this.mailProperties = mailProperties;
    this.passwords = passwords;
    this.passwordPolicy = passwordPolicy;
    this.inspectorProfileService = inspectorProfileService;
  }

  @Transactional
  public InspectorApplicationResponse submit(
      InspectorApplicationSubmissionRequest request,
      String ip,
      String userAgent,
      String correlationId) {
    String email = User.normalizeEmail(request.email());
    if (users.findByNormalizedEmail(email).isPresent()) {
      throw new AuthException(
          HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS", "Email is already registered.");
    }
    if (request.pilotLicenseExpiresAt() == null
        || !request.pilotLicenseExpiresAt().isAfter(Instant.now())) {
      throw new AuthException(
          HttpStatus.BAD_REQUEST,
          "INVALID_PILOT_LICENSE_EXPIRY",
          "Pilot license expiry must be in the future.");
    }
    applications.findByNormalizedEmail(email).ifPresent(this::purgePreviousRejectedApplication);
    if (applications.existsByNormalizedEmail(email)) {
      throw new AuthException(
          HttpStatus.CONFLICT,
          "APPLICATION_ALREADY_PENDING",
          "A reviewable application already exists for this email.");
    }
    String className = licenseClasses.requireActiveName(request.pilotLicenseClass());
    registrationOtp.verify(request.otpChallengeToken(), request.otpCode(), email);
    documents.validateApplicationLicenseReference(request.licenseScanFileKey());
    requireNonEmptyStream(
        documents.openApplicationLicenseScan(request.licenseScanFileKey()),
        "INVALID_LICENSE_SCAN",
        "License scan is empty",
        "License scan could not be read");
    documents.validateApplicationCitizenIdReference(request.citizenIdFrontFileKey());
    requireNonEmptyStream(
        documents.openCitizenIdScan(request.citizenIdFrontFileKey()),
        "INVALID_CITIZEN_ID_SCAN",
        "Citizen ID front scan is empty",
        "Citizen ID front scan could not be read");
    documents.validateApplicationCitizenIdReference(request.citizenIdBackFileKey());
    requireNonEmptyStream(
        documents.openCitizenIdScan(request.citizenIdBackFileKey()),
        "INVALID_CITIZEN_ID_SCAN",
        "Citizen ID back scan is empty",
        "Citizen ID back scan could not be read");
    passwordPolicy.validate(request.password(), email, request.fullName());
    InspectorApplication application =
        new InspectorApplication(
            request.email().trim(),
            email,
            request.fullName().trim(),
            trim(request.phoneNumber()),
            trim(request.citizenId()),
            trim(request.address()),
            trim(request.pilotLicenseNumber()),
            className,
            request.pilotLicenseExpiresAt(),
            request.licenseScanFileKey(),
            request.citizenIdFrontFileKey(),
            request.citizenIdBackFileKey(),
            correlationId,
            passwords.encode(request.password()));
    application = applications.saveAndFlush(application);
    events.publishEvent(
        new com.smartdroneinspection.users.events.InspectorApplicationSubmittedEvent(
            application.getId()));
    sendApplicationReceipt(application);
    audit.record(
        null, null, "INSPECTOR_APPLICATION_SUBMITTED", "PENDING_REVIEW", null, null, correlationId);
    return toResponse(application);
  }

  @Transactional(readOnly = true)
  public List<InspectorApplicationResponse> listPending() {
    return applications.findAllByStatusOrderByCreatedAtAsc("PENDING_REVIEW").stream()
        .map(this::toResponse)
        .toList();
  }

  @Transactional(readOnly = true)
  public List<InspectorApplicationResponse> listApprovedAwaitingContract() {
    return applications.findAllByStatusOrderByCreatedAtAsc("APPROVED").stream()
        .filter(app -> app.getApprovedUserId() != null)
        .filter(
            app ->
                profiles
                    .findById(app.getApprovedUserId())
                    .map(
                        profile ->
                            profile.getPartnerContractFileKey() == null
                                || profile.getPartnerContractFileKey().isBlank())
                    .orElse(true))
        .map(this::toResponse)
        .toList();
  }

  @Transactional(readOnly = true)
  public InspectorApplicationResponse get(UUID id) {
    return toResponse(find(id));
  }

  @Transactional
  public UserResponse approve(
      UUID id, UUID managerId, String ip, String userAgent, String correlationId) {
    InspectorApplication application = find(id);
    if (!"PENDING_REVIEW".equals(application.getStatus())) {
      throw new BusinessException(
          HttpStatus.CONFLICT, "APPLICATION_NOT_PENDING", "Application is not pending review");
    }
    if (application.getSignedContractFileKey() == null
        || application.getSignedContractFileKey().isBlank()) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "SIGNED_CONTRACT_REQUIRED",
          "Upload the signed offline contract before approving this application");
    }
    if (users.findByNormalizedEmail(application.getNormalizedEmail()).isPresent()) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "EMAIL_ALREADY_EXISTS",
          "An account already exists for this application email");
    }
    requireMailTransport();
    User inspector =
        new User(
            application.getEmail(),
            application.getFullName(),
            application.getPhoneNumber(),
            null,
            application.getPasswordHash(),
            UserStatus.ACTIVE);
    inspector.setOtpVerified(true);
    inspector.addRole(UserRole.INSPECTOR);
    inspector = users.saveAndFlush(inspector);
    InspectorProfile profile = new InspectorProfile(inspector.getId());
    profile.updatePersonalDetails(application.getCitizenId(), null, application.getAddress(), null);
    profile.updateCitizenIdScans(
        application.getCitizenIdFrontFileKey(), application.getCitizenIdBackFileKey());
    profile.updatePilotLicense(
        application.getPilotLicenseNumber(),
        application.getPilotLicenseClass(),
        application.getPilotLicenseExpiresAt(),
        application.getLicenseScanFileKey());
    profile.recordSignedPartnerContract(
        application.getSignedContractFileKey(), application.getSignedContractSha256());
    profile.approveOnboarding(managerId);
    profiles.saveAndFlush(profile);
    application.approve(managerId, inspector.getId());
    applications.saveAndFlush(application);
    audit.record(
        managerId,
        null,
        "INSPECTOR_APPLICATION_APPROVED",
        "APPROVED",
        null,
        null,
        correlationId != null ? correlationId : application.getCorrelationId());
    sendDecisionEmail(
        application.getEmail(),
        application.getFullName(),
        "[SmartDroneInspection] Inspector application approved",
        "Hồ sơ và hợp đồng Inspector của bạn đã được phê duyệt. Tài khoản của bạn đã được kích hoạt trên hệ thống.");
    sendAccountSetupEmail(inspector);
    return new UserResponse(
        inspector.getId(),
        inspector.getEmail(),
        inspector.getFullName(),
        inspector.getPhoneNumber(),
        inspector.getAvatarUrl(),
        inspector.roleValues(),
        inspector.isVisionFallbackEnabled(),
        application.getPilotLicenseNumber(),
        application.getPilotLicenseClass(),
        application.getPilotLicenseExpiresAt(),
        null);
  }

  @Transactional
  public void reject(
      UUID id, UUID managerId, String reason, String ip, String userAgent, String correlationId) {
    InspectorApplication application = find(id);
    if (!"PENDING_REVIEW".equals(application.getStatus())) {
      throw new BusinessException(
          HttpStatus.CONFLICT, "APPLICATION_NOT_PENDING", "Application is not pending review");
    }
    application.reject(managerId, reason.trim());
    applications.saveAndFlush(application);
    deliverRejectionThenPurge(application);
  }

  @Transactional(readOnly = true)
  public InspectorPartnerLicenseDocumentService.InputStreamContent openLicenseScan(UUID id) {
    return documents.openApplicationLicenseScan(find(id).getLicenseScanFileKey());
  }

  @Transactional(readOnly = true)
  public InspectorPartnerLicenseDocumentService.InputStreamContent openCitizenIdScan(
      UUID id, String side) {
    InspectorApplication application = find(id);
    String fileKey =
        switch (normalizeCitizenIdSide(side)) {
          case "front" -> application.getCitizenIdFrontFileKey();
          case "back" -> application.getCitizenIdBackFileKey();
          default -> throw invalidCitizenIdSide();
        };
    return documents.openCitizenIdScan(fileKey);
  }

  @Transactional(readOnly = true)
  public InspectorPartnerLicenseDocumentService.InputStreamContent openSignedContract(UUID id) {
    String fileKey = find(id).getSignedContractFileKey();
    if (fileKey == null || fileKey.isBlank()) {
      throw new BusinessException(
          HttpStatus.NOT_FOUND,
          "SIGNED_CONTRACT_NOT_FOUND",
          "Signed contract has not been uploaded");
    }
    return documents.openContract(fileKey);
  }

  @Transactional
  public InspectorApplicationResponse uploadSignedContract(
      UUID id, MultipartFile file, UUID managerId) {
    InspectorApplication application = find(id);
    if (!"PENDING_REVIEW".equals(application.getStatus())
        && !"APPROVED".equals(application.getStatus())) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "APPLICATION_INVALID_STATE",
          "Signed contract can only be uploaded for pending or approved applications");
    }
    var stored = documents.uploadContract(file);
    application.attachSignedContract(stored.fileKey(), stored.sha256Hex());
    applications.saveAndFlush(application);
    if (application.getApprovedUserId() != null) {
      inspectorProfileService.recordSignedPartnerContract(
          application.getApprovedUserId(), stored.fileKey(), stored.sha256Hex(), managerId);
    }
    audit.record(
        managerId,
        application.getApprovedUserId(),
        "INSPECTOR_SIGNED_CONTRACT_UPLOADED",
        application.getStatus(),
        null,
        null,
        application.getCorrelationId());
    return toResponse(application);
  }

  public void retryRejectionCleanup(UUID id) {
    InspectorApplication application = find(id);
    if (!"REJECTED".equals(application.getStatus())
        || !"SENT".equals(application.getNotificationState())) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "REJECTION_CLEANUP_NOT_READY",
          "Rejection email must be sent before cleanup retry");
    }
    purgePreviousRejectedApplication(application);
  }

  public String uploadApplicationLicenseScan(MultipartFile file) {
    return documents.uploadApplicationLicenseScan(file);
  }

  public String uploadApplicationCitizenIdScan(MultipartFile file) {
    return documents.uploadApplicationCitizenIdScan(file);
  }

  private void sendApplicationReceipt(InspectorApplication application) {
    sendDecisionEmail(
        application.getEmail(),
        application.getFullName(),
        "[SmartDroneInspection] Đã nhận hồ sơ Inspector",
        "Chúng tôi đã nhận hồ sơ của bạn và gửi Manager xem xét. Vui lòng chờ email kết quả. Tài khoản chỉ được tạo sau khi hồ sơ được chấp thuận.");
  }

  private void deliverRejectionThenPurge(InspectorApplication application) {
    sendDecisionEmail(
        application.getEmail(),
        application.getFullName(),
        "[SmartDroneInspection] Kết quả hồ sơ Inspector",
        "Hồ sơ của bạn chưa được chấp thuận. Lý do: "
            + application.getRejectionReason()
            + "\n\nBạn có thể gửi hồ sơ mới sau khi bổ sung thông tin.");
    application.markNotificationSent();
    applications.saveAndFlush(application);
    purgePreviousRejectedApplication(application);
  }

  private void purgePreviousRejectedApplication(InspectorApplication application) {
    if (!"REJECTED".equals(application.getStatus())
        || !"SENT".equals(application.getNotificationState())) {
      throw new BusinessException(
          HttpStatus.CONFLICT,
          "APPLICATION_NOT_PURGEABLE",
          "Only emailed rejected applications may be purged");
    }
    try {
      String fileKey = application.getLicenseScanFileKey();
      if (fileKey != null && !fileKey.isBlank()) {
        documents.deleteApplicationLicenseScan(fileKey);
      }
      documents.deleteCitizenIdScan(application.getCitizenIdFrontFileKey());
      documents.deleteCitizenIdScan(application.getCitizenIdBackFileKey());
    } catch (IOException cleanupFailure) {
      application.recordCleanupAttempt(cleanupFailure.getMessage());
      applications.saveAndFlush(application);
      throw new BusinessException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "APPLICATION_FILE_CLEANUP_FAILED",
          "Rejection email was delivered but file cleanup failed; retry cleanup.");
    }
    UUID appId = application.getId();
    UUID reviewerId = application.getReviewedByUserId();
    applications.delete(application);
    applications.flush();
    audit.record(
        reviewerId,
        null,
        "INSPECTOR_APPLICATION_REJECTED_PURGED",
        "REJECTED",
        null,
        null,
        "application:" + appId);
  }

  private void sendAccountSetupEmail(User inspector) {
    sendDecisionEmail(
        inspector.getEmail(),
        inspector.getFullName(),
        "[SmartDroneInspection] Tài khoản Inspector đã sẵn sàng",
        "Tài khoản của bạn đã được kích hoạt. Bạn có thể đăng nhập ngay bằng email và mật khẩu đã tạo khi nộp hồ sơ.");
  }

  private void sendDecisionEmail(String email, String fullName, String subject, String body) {
    JavaMailSender sender = mailSender.getIfAvailable();
    if (sender == null
        || mailProperties.getEmailFrom() == null
        || mailProperties.getEmailFrom().isBlank()) {
      throw new BusinessException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "APPLICATION_EMAIL_UNAVAILABLE",
          "Decision email transport is not configured");
    }
    SimpleMailMessage message = new SimpleMailMessage();
    message.setFrom(mailProperties.getEmailFrom());
    message.setTo(email);
    message.setSubject(subject);
    message.setText(
        "Xin chào " + fullName + ",\n\n" + body + "\n\nTrân trọng,\nSmartDroneInspection");
    try {
      sender.send(message);
    } catch (RuntimeException ex) {
      throw new BusinessException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "APPLICATION_EMAIL_FAILED",
          "Email delivery failed; application data was retained");
    }
  }

  private void requireMailTransport() {
    if (mailSender.getIfAvailable() == null
        || mailProperties.getEmailFrom() == null
        || mailProperties.getEmailFrom().isBlank()) {
      throw new BusinessException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "APPLICATION_EMAIL_UNAVAILABLE",
          "Configure email before approving Inspector applications");
    }
  }

  private InspectorApplication find(UUID id) {
    return applications
        .findById(id)
        .orElseThrow(
            () ->
                new BusinessException(
                    HttpStatus.NOT_FOUND,
                    "APPLICATION_NOT_FOUND",
                    "Inspector application not found"));
  }

  private InspectorApplicationResponse toResponse(InspectorApplication app) {
    return new InspectorApplicationResponse(
        app.getId(),
        app.getEmail(),
        app.getFullName(),
        app.getPhoneNumber(),
        app.getCitizenId(),
        app.getAddress(),
        app.getPilotLicenseNumber(),
        app.getPilotLicenseClass(),
        app.getPilotLicenseExpiresAt(),
        app.getLicenseScanFileKey() != null,
        app.getCitizenIdFrontFileKey() != null && !app.getCitizenIdFrontFileKey().isBlank(),
        app.getCitizenIdBackFileKey() != null && !app.getCitizenIdBackFileKey().isBlank(),
        app.getSignedContractFileKey() != null && !app.getSignedContractFileKey().isBlank(),
        app.getSignedContractSha256(),
        app.getCleanupAttempts() > 0,
        app.getStatus(),
        app.getApprovedUserId(),
        app.getReviewedByUserId(),
        app.getReviewedAt(),
        app.getRejectionReason(),
        app.getCreatedAt());
  }

  private static String trim(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static void requireNonEmptyStream(
      InspectorPartnerLicenseDocumentService.InputStreamContent content,
      String code,
      String emptyMessage,
      String unreadableMessage) {
    try (var stream = content.stream()) {
      if (stream.read() < 0) {
        throw new BusinessException(HttpStatus.BAD_REQUEST, code, emptyMessage);
      }
    } catch (IOException exception) {
      throw new BusinessException(HttpStatus.BAD_REQUEST, code, unreadableMessage);
    }
  }

  private static String normalizeCitizenIdSide(String side) {
    if (side == null) {
      throw invalidCitizenIdSide();
    }
    String normalized = side.trim().toLowerCase(java.util.Locale.ROOT);
    if (!"front".equals(normalized) && !"back".equals(normalized)) {
      throw invalidCitizenIdSide();
    }
    return normalized;
  }

  private static BusinessException invalidCitizenIdSide() {
    return new BusinessException(
        HttpStatus.BAD_REQUEST, "INVALID_SIDE", "Citizen ID side must be 'front' or 'back'");
  }
}
