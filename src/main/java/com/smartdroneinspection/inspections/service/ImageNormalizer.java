package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import com.smartdroneinspection.shared.storage.ImageCompressionSupport;
import java.io.IOException;

/**
 * Decodes, normalizes oversized/rotated evidence photos (default max 1920 px Full HD long edge),
 * and generates a bounded 480 px thumbnail using {@link ImageCompressionSupport}.
 */
public final class ImageNormalizer {

  public static final int MAX_PRIMARY_LONG_EDGE = 1920;
  public static final int THUMBNAIL_LONG_EDGE = 480;

  private ImageNormalizer() {}

  public static NormalizedImage normalize(byte[] sourceBytes, String contentType)
      throws IOException {
    return normalize(sourceBytes, contentType, MediaCompressionPolicy.defaults());
  }

  public static NormalizedImage normalize(
      byte[] sourceBytes, String contentType, MediaCompressionPolicy policy) throws IOException {
    ImageCompressionSupport.NormalizedImageResult result =
        ImageCompressionSupport.normalize(sourceBytes, contentType, policy);
    if (result == null) {
      return null;
    }
    return new NormalizedImage(
        result.primaryBytes(),
        result.primaryContentType(),
        result.width(),
        result.height(),
        result.thumbnailBytes(),
        result.thumbnailContentType());
  }

  public static ImageCompressionSupport.PdfImageResult normalizeForPdf(
      byte[] sourceBytes, String contentType, MediaCompressionPolicy policy) {
    MediaCompressionPolicy effective = policy != null ? policy : MediaCompressionPolicy.defaults();
    return ImageCompressionSupport.normalizeForPdf(
        sourceBytes, contentType, effective.pdfImageMaxLongEdge(), effective.pdfImageJpegQuality());
  }

  public record NormalizedImage(
      byte[] primaryBytes,
      String primaryContentType,
      int width,
      int height,
      byte[] thumbnailBytes,
      String thumbnailContentType) {}
}
