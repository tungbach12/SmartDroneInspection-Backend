package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.inspections.api.dto.request.UpdatePlatformMediaSettingsRequest;
import com.smartdroneinspection.inspections.api.dto.response.PlatformMediaSettingsResponse;
import com.smartdroneinspection.inspections.domain.PlatformMediaSettings;
import com.smartdroneinspection.inspections.repository.PlatformMediaSettingsRepository;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort;
import com.smartdroneinspection.shared.api.PlatformAuditPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service managing Admin-configurable image and video compression policies. */
@Service
public class PlatformMediaSettingsService implements MediaCompressionPolicyPort {

  private final PlatformMediaSettingsRepository repository;
  private final UserAccess users;
  private final PlatformAuditPort audit;

  public PlatformMediaSettingsService(
      PlatformMediaSettingsRepository repository, UserAccess users, PlatformAuditPort audit) {
    this.repository = repository;
    this.users = users;
    this.audit = audit;
  }

  @Override
  @Transactional(readOnly = true)
  public MediaCompressionPolicy getMediaCompressionPolicy() {
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformMediaSettings::toPolicy)
        .orElseGet(MediaCompressionPolicy::defaults);
  }

  @Transactional(readOnly = true)
  public PlatformMediaSettingsResponse getSettings(UUID actorId) {
    requireAdmin(actorId);
    return repository
        .findFirstByOrderByUpdatedAtDesc()
        .map(PlatformMediaSettingsResponse::from)
        .orElseGet(PlatformMediaSettingsResponse::defaults);
  }

  @Transactional
  public PlatformMediaSettingsResponse updateSettings(
      UUID actorId, UpdatePlatformMediaSettingsRequest request) {
    requireAdmin(actorId);
    MediaCompressionPolicy policy = request.toPolicy();
    PlatformMediaSettings settings = repository.findFirstByOrderByUpdatedAtDesc().orElse(null);
    if (settings == null) {
      settings = new PlatformMediaSettings(policy, actorId);
    } else {
      settings.update(policy, actorId);
    }
    PlatformMediaSettings saved = repository.saveAndFlush(settings);
    audit.recordPlatformAction(
        actorId,
        "PLATFORM_MEDIA_SETTINGS",
        saved.getId(),
        "MEDIA_SETTINGS_UPDATED",
        "SUCCESS",
        "imageEnabled="
            + saved.isImageCompressionEnabled()
            + ", imageMaxLongEdge="
            + saved.getImageMaxLongEdge()
            + ", imageQuality="
            + saved.getImageJpegQuality()
            + ", videoEnabled="
            + saved.isVideoCompressionEnabled()
            + ", videoMax="
            + saved.getVideoMaxWidth()
            + "x"
            + saved.getVideoMaxHeight()
            + ", videoCrf="
            + saved.getVideoCrf());
    return PlatformMediaSettingsResponse.from(saved);
  }

  private void requireAdmin(UUID actorId) {
    UserAccess.ActiveUser actor =
        users
            .findActiveUser(actorId)
            .orElseThrow(
                () -> new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User not active"));
    if (!actor.hasRole(Roles.ADMIN)) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only Admin can manage platform media settings");
    }
  }
}
