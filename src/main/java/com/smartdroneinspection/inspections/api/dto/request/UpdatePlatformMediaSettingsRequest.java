package com.smartdroneinspection.inspections.api.dto.request;

import com.smartdroneinspection.inspections.domain.PlatformMediaSettings;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdatePlatformMediaSettingsRequest(
    @NotNull Boolean imageCompressionEnabled,
    @NotNull
        @Min(PlatformMediaSettings.MIN_IMAGE_MAX_LONG_EDGE)
        @Max(PlatformMediaSettings.MAX_IMAGE_MAX_LONG_EDGE)
        Integer imageMaxLongEdge,
    @NotNull
        @Min(PlatformMediaSettings.MIN_JPEG_QUALITY)
        @Max(PlatformMediaSettings.MAX_JPEG_QUALITY)
        Integer imageJpegQuality,
    @NotNull
        @Min(PlatformMediaSettings.MIN_REENCODE_THRESHOLD_KB)
        @Max(PlatformMediaSettings.MAX_REENCODE_THRESHOLD_KB)
        Integer imageReencodeThresholdKb,
    @NotNull
        @Min(PlatformMediaSettings.MIN_THUMBNAIL_LONG_EDGE)
        @Max(PlatformMediaSettings.MAX_THUMBNAIL_LONG_EDGE)
        Integer thumbnailLongEdge,
    @NotNull
        @Min(PlatformMediaSettings.MIN_JPEG_QUALITY)
        @Max(PlatformMediaSettings.MAX_JPEG_QUALITY)
        Integer thumbnailJpegQuality,
    @NotNull
        @Min(PlatformMediaSettings.MIN_PDF_IMAGE_LONG_EDGE)
        @Max(PlatformMediaSettings.MAX_PDF_IMAGE_LONG_EDGE)
        Integer pdfImageMaxLongEdge,
    @NotNull
        @Min(PlatformMediaSettings.MIN_JPEG_QUALITY)
        @Max(PlatformMediaSettings.MAX_JPEG_QUALITY)
        Integer pdfImageJpegQuality,
    @NotNull Boolean videoCompressionEnabled,
    @NotNull
        @Min(PlatformMediaSettings.MIN_VIDEO_MAX_WIDTH)
        @Max(PlatformMediaSettings.MAX_VIDEO_MAX_WIDTH)
        Integer videoMaxWidth,
    @NotNull
        @Min(PlatformMediaSettings.MIN_VIDEO_MAX_HEIGHT)
        @Max(PlatformMediaSettings.MAX_VIDEO_MAX_HEIGHT)
        Integer videoMaxHeight,
    @NotNull @Min(PlatformMediaSettings.MIN_VIDEO_CRF) @Max(PlatformMediaSettings.MAX_VIDEO_CRF)
        Integer videoCrf,
    @NotBlank @Pattern(regexp = "^(ultrafast|superfast|veryfast|faster|fast|medium|slow)$")
        String videoPreset,
    @NotNull
        @Min(PlatformMediaSettings.MIN_VIDEO_AUDIO_BITRATE_KBPS)
        @Max(PlatformMediaSettings.MAX_VIDEO_AUDIO_BITRATE_KBPS)
        Integer videoAudioBitrateKbps) {

  @AssertTrue(message = "thumbnailLongEdge must be less than or equal to imageMaxLongEdge")
  public boolean isThumbnailWithinImageLimit() {
    return thumbnailLongEdge == null
        || imageMaxLongEdge == null
        || thumbnailLongEdge <= imageMaxLongEdge;
  }

  public MediaCompressionPolicy toPolicy() {
    return new MediaCompressionPolicy(
        Boolean.TRUE.equals(imageCompressionEnabled),
        imageMaxLongEdge,
        imageJpegQuality,
        imageReencodeThresholdKb,
        thumbnailLongEdge,
        thumbnailJpegQuality,
        pdfImageMaxLongEdge,
        pdfImageJpegQuality,
        Boolean.TRUE.equals(videoCompressionEnabled),
        videoMaxWidth,
        videoMaxHeight,
        videoCrf,
        videoPreset,
        videoAudioBitrateKbps);
  }
}
