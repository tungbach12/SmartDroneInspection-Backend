package com.smartdroneinspection.inspections.domain;

import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Platform-wide image and video compression configuration managed by Admin. */
@Entity
@Table(name = "platform_media_settings")
public class PlatformMediaSettings {

  public static final int MIN_IMAGE_MAX_LONG_EDGE = 720;
  public static final int MAX_IMAGE_MAX_LONG_EDGE = 4096;
  public static final int MIN_JPEG_QUALITY = 40;
  public static final int MAX_JPEG_QUALITY = 95;
  public static final int MIN_REENCODE_THRESHOLD_KB = 50;
  public static final int MAX_REENCODE_THRESHOLD_KB = 10240;
  public static final int MIN_THUMBNAIL_LONG_EDGE = 160;
  public static final int MAX_THUMBNAIL_LONG_EDGE = 1080;
  public static final int MIN_PDF_IMAGE_LONG_EDGE = 480;
  public static final int MAX_PDF_IMAGE_LONG_EDGE = 1920;

  public static final int MIN_VIDEO_MAX_WIDTH = 640;
  public static final int MAX_VIDEO_MAX_WIDTH = 3840;
  public static final int MIN_VIDEO_MAX_HEIGHT = 360;
  public static final int MAX_VIDEO_MAX_HEIGHT = 2160;
  public static final int MIN_VIDEO_CRF = 18;
  public static final int MAX_VIDEO_CRF = 35;
  public static final int MIN_VIDEO_AUDIO_BITRATE_KBPS = 64;
  public static final int MAX_VIDEO_AUDIO_BITRATE_KBPS = 320;
  public static final Set<String> ALLOWED_VIDEO_PRESETS =
      Set.of("ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow");

  @Id @GeneratedValue private UUID id;

  @Column(name = "image_compression_enabled", nullable = false)
  private boolean imageCompressionEnabled =
      MediaCompressionPolicyPort.DEFAULT_IMAGE_COMPRESSION_ENABLED;

  @Column(name = "image_max_long_edge", nullable = false)
  private int imageMaxLongEdge = MediaCompressionPolicyPort.DEFAULT_IMAGE_MAX_LONG_EDGE;

  @Column(name = "image_jpeg_quality", nullable = false)
  private int imageJpegQuality = MediaCompressionPolicyPort.DEFAULT_IMAGE_JPEG_QUALITY;

  @Column(name = "image_reencode_threshold_kb", nullable = false)
  private int imageReencodeThresholdKb =
      MediaCompressionPolicyPort.DEFAULT_IMAGE_REENCODE_THRESHOLD_KB;

  @Column(name = "thumbnail_long_edge", nullable = false)
  private int thumbnailLongEdge = MediaCompressionPolicyPort.DEFAULT_THUMBNAIL_LONG_EDGE;

  @Column(name = "thumbnail_jpeg_quality", nullable = false)
  private int thumbnailJpegQuality = MediaCompressionPolicyPort.DEFAULT_THUMBNAIL_JPEG_QUALITY;

  @Column(name = "pdf_image_max_long_edge", nullable = false)
  private int pdfImageMaxLongEdge = MediaCompressionPolicyPort.DEFAULT_PDF_IMAGE_MAX_LONG_EDGE;

  @Column(name = "pdf_image_jpeg_quality", nullable = false)
  private int pdfImageJpegQuality = MediaCompressionPolicyPort.DEFAULT_PDF_IMAGE_JPEG_QUALITY;

  @Column(name = "video_compression_enabled", nullable = false)
  private boolean videoCompressionEnabled =
      MediaCompressionPolicyPort.DEFAULT_VIDEO_COMPRESSION_ENABLED;

  @Column(name = "video_max_width", nullable = false)
  private int videoMaxWidth = MediaCompressionPolicyPort.DEFAULT_VIDEO_MAX_WIDTH;

  @Column(name = "video_max_height", nullable = false)
  private int videoMaxHeight = MediaCompressionPolicyPort.DEFAULT_VIDEO_MAX_HEIGHT;

  @Column(name = "video_crf", nullable = false)
  private int videoCrf = MediaCompressionPolicyPort.DEFAULT_VIDEO_CRF;

  @Column(name = "video_preset", nullable = false, length = 20)
  private String videoPreset = MediaCompressionPolicyPort.DEFAULT_VIDEO_PRESET;

  @Column(name = "video_audio_bitrate_kbps", nullable = false)
  private int videoAudioBitrateKbps = MediaCompressionPolicyPort.DEFAULT_VIDEO_AUDIO_BITRATE_KBPS;

  @Column(name = "updated_by_user_id")
  private UUID updatedByUserId;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  protected PlatformMediaSettings() {}

  public PlatformMediaSettings(MediaCompressionPolicy policy, UUID updatedByUserId) {
    update(policy, updatedByUserId);
  }

  public void update(MediaCompressionPolicy policy, UUID updatedByUserId) {
    if (policy == null) {
      throw new IllegalArgumentException("Media compression policy must not be null");
    }
    validateRange(
        policy.imageMaxLongEdge(),
        MIN_IMAGE_MAX_LONG_EDGE,
        MAX_IMAGE_MAX_LONG_EDGE,
        "imageMaxLongEdge");
    validateRange(
        policy.imageJpegQuality(), MIN_JPEG_QUALITY, MAX_JPEG_QUALITY, "imageJpegQuality");
    validateRange(
        policy.imageReencodeThresholdKb(),
        MIN_REENCODE_THRESHOLD_KB,
        MAX_REENCODE_THRESHOLD_KB,
        "imageReencodeThresholdKb");
    validateRange(
        policy.thumbnailLongEdge(),
        MIN_THUMBNAIL_LONG_EDGE,
        MAX_THUMBNAIL_LONG_EDGE,
        "thumbnailLongEdge");
    if (policy.thumbnailLongEdge() > policy.imageMaxLongEdge()) {
      throw new IllegalArgumentException(
          "thumbnailLongEdge must be less than or equal to imageMaxLongEdge");
    }
    validateRange(
        policy.thumbnailJpegQuality(), MIN_JPEG_QUALITY, MAX_JPEG_QUALITY, "thumbnailJpegQuality");
    validateRange(
        policy.pdfImageMaxLongEdge(),
        MIN_PDF_IMAGE_LONG_EDGE,
        MAX_PDF_IMAGE_LONG_EDGE,
        "pdfImageMaxLongEdge");
    validateRange(
        policy.pdfImageJpegQuality(), MIN_JPEG_QUALITY, MAX_JPEG_QUALITY, "pdfImageJpegQuality");
    validateRange(
        policy.videoMaxWidth(), MIN_VIDEO_MAX_WIDTH, MAX_VIDEO_MAX_WIDTH, "videoMaxWidth");
    validateRange(
        policy.videoMaxHeight(), MIN_VIDEO_MAX_HEIGHT, MAX_VIDEO_MAX_HEIGHT, "videoMaxHeight");
    validateRange(policy.videoCrf(), MIN_VIDEO_CRF, MAX_VIDEO_CRF, "videoCrf");
    validateRange(
        policy.videoAudioBitrateKbps(),
        MIN_VIDEO_AUDIO_BITRATE_KBPS,
        MAX_VIDEO_AUDIO_BITRATE_KBPS,
        "videoAudioBitrateKbps");
    String normalizedPreset =
        policy.videoPreset() == null ? "" : policy.videoPreset().trim().toLowerCase();
    if (!ALLOWED_VIDEO_PRESETS.contains(normalizedPreset)) {
      throw new IllegalArgumentException("Unsupported FFmpeg preset: " + policy.videoPreset());
    }

    this.imageCompressionEnabled = policy.imageCompressionEnabled();
    this.imageMaxLongEdge = policy.imageMaxLongEdge();
    this.imageJpegQuality = policy.imageJpegQuality();
    this.imageReencodeThresholdKb = policy.imageReencodeThresholdKb();
    this.thumbnailLongEdge = policy.thumbnailLongEdge();
    this.thumbnailJpegQuality = policy.thumbnailJpegQuality();
    this.pdfImageMaxLongEdge = policy.pdfImageMaxLongEdge();
    this.pdfImageJpegQuality = policy.pdfImageJpegQuality();
    this.videoCompressionEnabled = policy.videoCompressionEnabled();
    this.videoMaxWidth = policy.videoMaxWidth();
    this.videoMaxHeight = policy.videoMaxHeight();
    this.videoCrf = policy.videoCrf();
    this.videoPreset = normalizedPreset;
    this.videoAudioBitrateKbps = policy.videoAudioBitrateKbps();
    this.updatedByUserId = updatedByUserId;
    this.updatedAt = Instant.now();
  }

  public MediaCompressionPolicy toPolicy() {
    return new MediaCompressionPolicy(
        imageCompressionEnabled,
        imageMaxLongEdge,
        imageJpegQuality,
        imageReencodeThresholdKb,
        thumbnailLongEdge,
        thumbnailJpegQuality,
        pdfImageMaxLongEdge,
        pdfImageJpegQuality,
        videoCompressionEnabled,
        videoMaxWidth,
        videoMaxHeight,
        videoCrf,
        videoPreset,
        videoAudioBitrateKbps);
  }

  private static void validateRange(int value, int min, int max, String field) {
    if (value < min || value > max) {
      throw new IllegalArgumentException(
          field + " must be between " + min + " and " + max + " (got " + value + ")");
    }
  }

  public UUID getId() {
    return id;
  }

  public boolean isImageCompressionEnabled() {
    return imageCompressionEnabled;
  }

  public int getImageMaxLongEdge() {
    return imageMaxLongEdge;
  }

  public int getImageJpegQuality() {
    return imageJpegQuality;
  }

  public int getImageReencodeThresholdKb() {
    return imageReencodeThresholdKb;
  }

  public int getThumbnailLongEdge() {
    return thumbnailLongEdge;
  }

  public int getThumbnailJpegQuality() {
    return thumbnailJpegQuality;
  }

  public int getPdfImageMaxLongEdge() {
    return pdfImageMaxLongEdge;
  }

  public int getPdfImageJpegQuality() {
    return pdfImageJpegQuality;
  }

  public boolean isVideoCompressionEnabled() {
    return videoCompressionEnabled;
  }

  public int getVideoMaxWidth() {
    return videoMaxWidth;
  }

  public int getVideoMaxHeight() {
    return videoMaxHeight;
  }

  public int getVideoCrf() {
    return videoCrf;
  }

  public String getVideoPreset() {
    return videoPreset;
  }

  public int getVideoAudioBitrateKbps() {
    return videoAudioBitrateKbps;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
