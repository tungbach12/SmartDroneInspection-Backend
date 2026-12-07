package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.inspections.api.dto.request.UpdatePlatformMediaSettingsRequest;
import com.smartdroneinspection.inspections.api.dto.response.PlatformMediaSettingsResponse;
import com.smartdroneinspection.inspections.domain.PlatformMediaSettings;
import com.smartdroneinspection.inspections.repository.PlatformMediaSettingsRepository;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import com.smartdroneinspection.shared.api.PlatformAuditPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PlatformMediaSettingsServiceTest {

  private PlatformMediaSettingsRepository repository;
  private UserAccess users;
  private PlatformAuditPort audit;
  private PlatformMediaSettingsService service;

  @BeforeEach
  void setUp() {
    repository = mock(PlatformMediaSettingsRepository.class);
    users = mock(UserAccess.class);
    audit = mock(PlatformAuditPort.class);
    service = new PlatformMediaSettingsService(repository, users, audit);
  }

  @Test
  void defaultsToFullHdImageAndVideoCompressionSettings() {
    when(repository.findFirstByOrderByUpdatedAtDesc()).thenReturn(Optional.empty());

    MediaCompressionPolicy policy = service.getMediaCompressionPolicy();

    assertThat(policy.imageCompressionEnabled()).isTrue();
    assertThat(policy.imageMaxLongEdge()).isEqualTo(1920);
    assertThat(policy.imageJpegQuality()).isEqualTo(85);
    assertThat(policy.imageReencodeThresholdKb()).isEqualTo(500);
    assertThat(policy.thumbnailLongEdge()).isEqualTo(480);
    assertThat(policy.thumbnailJpegQuality()).isEqualTo(80);
    assertThat(policy.pdfImageMaxLongEdge()).isEqualTo(1024);
    assertThat(policy.pdfImageJpegQuality()).isEqualTo(80);
    assertThat(policy.videoCompressionEnabled()).isTrue();
    assertThat(policy.videoMaxWidth()).isEqualTo(1920);
    assertThat(policy.videoMaxHeight()).isEqualTo(1080);
    assertThat(policy.videoCrf()).isEqualTo(23);
    assertThat(policy.videoPreset()).isEqualTo("veryfast");
    assertThat(policy.videoAudioBitrateKbps()).isEqualTo(128);
  }

  @Test
  void adminCanUpdateImageAndVideoCompressionSettingsAndRecordsAudit() {
    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(
                new ActiveUser(
                    adminId,
                    Set.of(Roles.ADMIN),
                    "Admin User",
                    "admin@smartdrone.local",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null)));
    when(repository.findFirstByOrderByUpdatedAtDesc()).thenReturn(Optional.empty());
    when(repository.saveAndFlush(any(PlatformMediaSettings.class)))
        .thenAnswer(inv -> inv.getArgument(0));

    UpdatePlatformMediaSettingsRequest request =
        new UpdatePlatformMediaSettingsRequest(
            true, 1280, 78, 350, 360, 75, 800, 75, true, 1280, 720, 26, "fast", 96);

    PlatformMediaSettingsResponse updated = service.updateSettings(adminId, request);

    assertThat(updated.imageMaxLongEdge()).isEqualTo(1280);
    assertThat(updated.imageJpegQuality()).isEqualTo(78);
    assertThat(updated.videoMaxWidth()).isEqualTo(1280);
    assertThat(updated.videoMaxHeight()).isEqualTo(720);
    assertThat(updated.videoCrf()).isEqualTo(26);
    assertThat(updated.videoPreset()).isEqualTo("fast");
    assertThat(updated.updatedByUserId()).isEqualTo(adminId);

    verify(audit)
        .recordPlatformAction(
            eq(adminId),
            eq("PLATFORM_MEDIA_SETTINGS"),
            any(),
            eq("MEDIA_SETTINGS_UPDATED"),
            eq("SUCCESS"),
            any());
  }

  @Test
  void rejectsNonAdminFromReadingOrUpdatingSettings() {
    UUID inspectorId = UUID.randomUUID();
    when(users.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(
                new ActiveUser(
                    inspectorId,
                    Set.of(Roles.INSPECTOR),
                    "Inspector",
                    "inspector@smartdrone.local",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null)));

    assertThatThrownBy(() -> service.getSettings(inspectorId))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).status())
        .isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void rejectsInvalidMediaCompressionBoundsAndPreset() {
    MediaCompressionPolicy defaults = MediaCompressionPolicy.defaults();
    MediaCompressionPolicy badImageEdge =
        new MediaCompressionPolicy(
            true, 500, 85, 500, 480, 80, 1024, 80, true, 1920, 1080, 23, "veryfast", 128);
    assertThatThrownBy(() -> new PlatformMediaSettings(badImageEdge, UUID.randomUUID()))
        .isInstanceOf(IllegalArgumentException.class);

    MediaCompressionPolicy badPreset =
        new MediaCompressionPolicy(
            defaults.imageCompressionEnabled(),
            defaults.imageMaxLongEdge(),
            defaults.imageJpegQuality(),
            defaults.imageReencodeThresholdKb(),
            defaults.thumbnailLongEdge(),
            defaults.thumbnailJpegQuality(),
            defaults.pdfImageMaxLongEdge(),
            defaults.pdfImageJpegQuality(),
            true,
            1920,
            1080,
            23,
            "placebo",
            128);
    assertThatThrownBy(() -> new PlatformMediaSettings(badPreset, UUID.randomUUID()))
        .isInstanceOf(IllegalArgumentException.class);

    MediaCompressionPolicy thumbnailLargerThanPrimary =
        new MediaCompressionPolicy(
            true, 720, 85, 500, 900, 80, 1024, 80, true, 1920, 1080, 23, "veryfast", 128);
    assertThatThrownBy(
            () -> new PlatformMediaSettings(thumbnailLargerThanPrimary, UUID.randomUUID()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
