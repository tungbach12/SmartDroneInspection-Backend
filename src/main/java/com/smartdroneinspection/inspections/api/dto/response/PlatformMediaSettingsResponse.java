package com.smartdroneinspection.inspections.api.dto.response;

import com.smartdroneinspection.inspections.domain.PlatformMediaSettings;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import java.time.Instant;
import java.util.UUID;

public record PlatformMediaSettingsResponse(
    boolean imageCompressionEnabled,
    int imageMaxLongEdge,
    int imageJpegQuality,
    int imageReencodeThresholdKb,
    int thumbnailLongEdge,
    int thumbnailJpegQuality,
    int pdfImageMaxLongEdge,
    int pdfImageJpegQuality,
    boolean videoCompressionEnabled,
    int videoMaxWidth,
    int videoMaxHeight,
    int videoCrf,
    String videoPreset,
    int videoAudioBitrateKbps,
    UUID updatedByUserId,
    Instant updatedAt) {

  public static PlatformMediaSettingsResponse from(PlatformMediaSettings settings) {
    return fromPolicy(settings.toPolicy(), settings.getUpdatedByUserId(), settings.getUpdatedAt());
  }

  public static PlatformMediaSettingsResponse defaults() {
    return fromPolicy(MediaCompressionPolicy.defaults(), null, null);
  }

  private static PlatformMediaSettingsResponse fromPolicy(
      MediaCompressionPolicy p, UUID updatedByUserId, Instant updatedAt) {
    return new PlatformMediaSettingsResponse(
        p.imageCompressionEnabled(),
        p.imageMaxLongEdge(),
        p.imageJpegQuality(),
        p.imageReencodeThresholdKb(),
        p.thumbnailLongEdge(),
        p.thumbnailJpegQuality(),
        p.pdfImageMaxLongEdge(),
        p.pdfImageJpegQuality(),
        p.videoCompressionEnabled(),
        p.videoMaxWidth(),
        p.videoMaxHeight(),
        p.videoCrf(),
        p.videoPreset(),
        p.videoAudioBitrateKbps(),
        updatedByUserId,
        updatedAt);
  }
}
