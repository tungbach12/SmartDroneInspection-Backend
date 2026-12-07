package com.smartdroneinspection.shared.api;

/** Read boundary exposing Admin-configured image and video compression policies across modules. */
public interface MediaCompressionPolicyPort {

  boolean DEFAULT_IMAGE_COMPRESSION_ENABLED = true;
  int DEFAULT_IMAGE_MAX_LONG_EDGE = 1920;
  int DEFAULT_IMAGE_JPEG_QUALITY = 85;
  int DEFAULT_IMAGE_REENCODE_THRESHOLD_KB = 500;
  int DEFAULT_THUMBNAIL_LONG_EDGE = 480;
  int DEFAULT_THUMBNAIL_JPEG_QUALITY = 80;
  int DEFAULT_PDF_IMAGE_MAX_LONG_EDGE = 1024;
  int DEFAULT_PDF_IMAGE_JPEG_QUALITY = 80;

  boolean DEFAULT_VIDEO_COMPRESSION_ENABLED = true;
  int DEFAULT_VIDEO_MAX_WIDTH = 1920;
  int DEFAULT_VIDEO_MAX_HEIGHT = 1080;
  int DEFAULT_VIDEO_CRF = 23;
  String DEFAULT_VIDEO_PRESET = "veryfast";
  int DEFAULT_VIDEO_AUDIO_BITRATE_KBPS = 128;

  record MediaCompressionPolicy(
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
      int videoAudioBitrateKbps) {

    public static MediaCompressionPolicy defaults() {
      return new MediaCompressionPolicy(
          DEFAULT_IMAGE_COMPRESSION_ENABLED,
          DEFAULT_IMAGE_MAX_LONG_EDGE,
          DEFAULT_IMAGE_JPEG_QUALITY,
          DEFAULT_IMAGE_REENCODE_THRESHOLD_KB,
          DEFAULT_THUMBNAIL_LONG_EDGE,
          DEFAULT_THUMBNAIL_JPEG_QUALITY,
          DEFAULT_PDF_IMAGE_MAX_LONG_EDGE,
          DEFAULT_PDF_IMAGE_JPEG_QUALITY,
          DEFAULT_VIDEO_COMPRESSION_ENABLED,
          DEFAULT_VIDEO_MAX_WIDTH,
          DEFAULT_VIDEO_MAX_HEIGHT,
          DEFAULT_VIDEO_CRF,
          DEFAULT_VIDEO_PRESET,
          DEFAULT_VIDEO_AUDIO_BITRATE_KBPS);
    }
  }

  MediaCompressionPolicy getMediaCompressionPolicy();
}
