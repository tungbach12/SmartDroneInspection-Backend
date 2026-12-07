package com.smartdroneinspection.inspections.spi;

import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Outbound port for asynchronous video media transcoding, frame extraction, and poster creation.
 *
 * <p>Implementations live in {@code infrastructure/media} and keep external process execution out
 * of the {@code inspections} domain/service module.
 */
public interface VideoTranscodePort {

  TranscodeResult transcodeTo1080pFaststart(Path rawVideoFile, Path workDirectory)
      throws IOException;

  default TranscodeResult transcode(
      Path rawVideoFile, Path workDirectory, VideoTranscodeOptions options) throws IOException {
    return transcodeTo1080pFaststart(rawVideoFile, workDirectory);
  }

  default List<SampledFrame> sampleFrames(
      Path videoFile, Path workDirectory, double intervalSeconds, int maxFrames)
      throws IOException {
    throw new UnsupportedOperationException("Video frame sampling is not supported");
  }

  default byte[] extractFrameAtTimestamp(
      Path videoFile, double timestampSeconds, Path workDirectory) throws IOException {
    throw new UnsupportedOperationException("Video frame extraction is not supported");
  }

  record VideoTranscodeOptions(
      boolean compressionEnabled,
      int maxWidth,
      int maxHeight,
      int crf,
      String preset,
      int audioBitrateKbps,
      int posterMaxLongEdge,
      int posterJpegQualityPct) {

    public static VideoTranscodeOptions defaults() {
      return new VideoTranscodeOptions(
          MediaCompressionPolicyPort.DEFAULT_VIDEO_COMPRESSION_ENABLED,
          MediaCompressionPolicyPort.DEFAULT_VIDEO_MAX_WIDTH,
          MediaCompressionPolicyPort.DEFAULT_VIDEO_MAX_HEIGHT,
          MediaCompressionPolicyPort.DEFAULT_VIDEO_CRF,
          MediaCompressionPolicyPort.DEFAULT_VIDEO_PRESET,
          MediaCompressionPolicyPort.DEFAULT_VIDEO_AUDIO_BITRATE_KBPS,
          MediaCompressionPolicyPort.DEFAULT_THUMBNAIL_LONG_EDGE,
          MediaCompressionPolicyPort.DEFAULT_THUMBNAIL_JPEG_QUALITY);
    }

    public static VideoTranscodeOptions from(MediaCompressionPolicy policy) {
      if (policy == null) {
        return defaults();
      }
      return new VideoTranscodeOptions(
          policy.videoCompressionEnabled(),
          policy.videoMaxWidth(),
          policy.videoMaxHeight(),
          policy.videoCrf(),
          policy.videoPreset(),
          policy.videoAudioBitrateKbps(),
          policy.thumbnailLongEdge(),
          policy.thumbnailJpegQuality());
    }
  }

  record SampledFrame(double timestampSeconds, Path imageFile) {}

  record TranscodeResult(
      Path processedVideoFile,
      String processedContentType,
      long processedSizeBytes,
      Path posterFile,
      String posterContentType,
      long posterSizeBytes,
      int width,
      int height,
      double durationSeconds) {}
}
