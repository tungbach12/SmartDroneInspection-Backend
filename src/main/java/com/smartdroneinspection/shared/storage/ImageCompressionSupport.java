package com.smartdroneinspection.shared.storage;

import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * Shared ImageIO/Java2D image normalization engine.
 *
 * <p>Supports memory-bounded decoding (source subsampling for ultra-high-resolution images), EXIF
 * orientation baking, multi-step progressive downscaling to avoid aliasing, WebP/TIFF conversion to
 * browser/PDF-safe formats, and smart byte-threshold re-encoding.
 */
public final class ImageCompressionSupport {

  private ImageCompressionSupport() {}

  public record NormalizedImageResult(
      byte[] primaryBytes,
      String primaryContentType,
      int width,
      int height,
      byte[] thumbnailBytes,
      String thumbnailContentType) {}

  public record PdfImageResult(byte[] bytes, String contentType) {}

  public record OptimizedImage(byte[] bytes, String contentType) {}

  public static NormalizedImageResult normalize(byte[] sourceBytes, String contentType)
      throws IOException {
    return normalize(sourceBytes, contentType, MediaCompressionPolicy.defaults());
  }

  public static NormalizedImageResult normalize(
      byte[] sourceBytes, String contentType, MediaCompressionPolicy policy) throws IOException {
    return normalizeInternal(sourceBytes, contentType, policy, true, true);
  }

  /**
   * Decodes and optimizes a single primary image without generating a thumbnail. Returns {@code
   * null} when the input bytes are empty or cannot be decoded by ImageIO.
   */
  public static OptimizedImage optimizeImage(
      byte[] sourceBytes, String contentType, MediaCompressionPolicy policy) throws IOException {
    NormalizedImageResult result = normalizeInternal(sourceBytes, contentType, policy, false, true);
    return result == null
        ? null
        : new OptimizedImage(result.primaryBytes(), result.primaryContentType());
  }

  /**
   * Best-effort optimization for decodable chat image attachments. Unrecognized, truncated, or
   * non-image payloads are returned unchanged so validation/stub tests are unaffected.
   */
  public static OptimizedImage optimizeChatImageIfDecodable(
      byte[] sourceBytes, String contentType, MediaCompressionPolicy policy) {
    if (sourceBytes == null
        || sourceBytes.length == 0
        || contentType == null
        || !contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
      return new OptimizedImage(sourceBytes, contentType);
    }
    try {
      NormalizedImageResult result =
          normalizeInternal(sourceBytes, contentType, policy, false, false);
      if (result == null) {
        return new OptimizedImage(sourceBytes, contentType);
      }
      return new OptimizedImage(result.primaryBytes(), result.primaryContentType());
    } catch (IOException | RuntimeException ex) {
      return new OptimizedImage(sourceBytes, contentType);
    }
  }

  /** Updates the filename extension when image normalization changes the MIME content type. */
  public static String normalizeFileNameExtension(String fileName, String targetContentType) {
    if (fileName == null || fileName.isBlank() || targetContentType == null) {
      return fileName;
    }
    String normalizedType = targetContentType.toLowerCase(Locale.ROOT);
    String targetExt;
    boolean alreadyMatches;
    String lowerName = fileName.toLowerCase(Locale.ROOT);
    if ("image/jpeg".equals(normalizedType) || "image/jpg".equals(normalizedType)) {
      targetExt = ".jpg";
      alreadyMatches = lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg");
    } else if ("image/png".equals(normalizedType)) {
      targetExt = ".png";
      alreadyMatches = lowerName.endsWith(".png");
    } else if ("image/gif".equals(normalizedType)) {
      targetExt = ".gif";
      alreadyMatches = lowerName.endsWith(".gif");
    } else {
      return fileName;
    }
    if (alreadyMatches) {
      return fileName;
    }
    int lastSep = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
    int dot = fileName.lastIndexOf('.');
    String stem = (dot > 0 && dot > lastSep + 1) ? fileName.substring(0, dot) : fileName;
    return stem + targetExt;
  }

  private static NormalizedImageResult normalizeInternal(
      byte[] sourceBytes,
      String contentType,
      MediaCompressionPolicy policy,
      boolean includeThumbnail,
      boolean convertWebpAndTiff)
      throws IOException {
    if (sourceBytes == null || sourceBytes.length == 0) {
      return null;
    }
    MediaCompressionPolicy effective = policy != null ? policy : MediaCompressionPolicy.defaults();

    int orientation =
        "image/jpeg".equalsIgnoreCase(contentType)
            ? ExifMetadataSupport.extractOrientation(sourceBytes)
            : 1;
    boolean requiresFormatConversion =
        convertWebpAndTiff
            && ("image/webp".equalsIgnoreCase(contentType)
                || "image/tiff".equalsIgnoreCase(contentType));

    int decodeTargetEdge =
        effective.imageCompressionEnabled()
            ? effective.imageMaxLongEdge()
            : (orientation == 1 && !requiresFormatConversion
                ? effective.thumbnailLongEdge()
                : Integer.MAX_VALUE / 4);

    DecodedImage decoded = decodeBounded(sourceBytes, decodeTargetEdge);
    if (decoded == null) {
      return null;
    }

    BufferedImage sourceImage = decoded.image();
    BufferedImage upright = null;
    BufferedImage primaryImage = null;
    BufferedImage thumbImage = null;
    try {
      upright = applyExifOrientation(sourceImage, orientation);
      int width = upright.getWidth();
      int height = upright.getHeight();
      int longEdge = Math.max(width, height);

      boolean preservePng =
          ("image/png".equalsIgnoreCase(contentType)
                  || "image/webp".equalsIgnoreCase(contentType)
                  || "image/tiff".equalsIgnoreCase(contentType))
              && hasTransparentPixels(upright);

      float primaryQuality = clampQuality(effective.imageJpegQuality());
      float thumbQuality = clampQuality(effective.thumbnailJpegQuality());
      int maxLongEdge = effective.imageMaxLongEdge();
      long thresholdBytes = effective.imageReencodeThresholdKb() * 1024L;

      byte[] primaryBytes;
      String primaryContentType;
      int primaryWidth;
      int primaryHeight;

      if (!effective.imageCompressionEnabled()) {
        // Compression disabled: keep original bytes unless EXIF rotation or format conversion
        // is required for safe rendering.
        if (orientation == 1 && !requiresFormatConversion) {
          primaryBytes = sourceBytes;
          primaryContentType = contentType;
          primaryWidth = decoded.originalWidth();
          primaryHeight = decoded.originalHeight();
        } else {
          primaryWidth = width;
          primaryHeight = height;
          if (preservePng) {
            primaryBytes = encodePng(upright);
            primaryContentType = "image/png";
          } else {
            primaryBytes = encodeJpeg(upright, primaryQuality);
            primaryContentType = "image/jpeg";
          }
        }
      } else {
        boolean needsResize = longEdge > maxLongEdge;
        boolean needsSizeReencode = sourceBytes.length > thresholdBytes;

        if (!needsResize && orientation == 1 && !requiresFormatConversion && !needsSizeReencode) {
          primaryBytes = sourceBytes;
          primaryContentType = contentType;
          primaryWidth = width;
          primaryHeight = height;
        } else if (!needsResize
            && orientation == 1
            && !requiresFormatConversion
            && needsSizeReencode) {
          primaryWidth = width;
          primaryHeight = height;
          byte[] candidate = preservePng ? encodePng(upright) : encodeJpeg(upright, primaryQuality);
          if (candidate.length < sourceBytes.length) {
            primaryBytes = candidate;
            primaryContentType = preservePng ? "image/png" : "image/jpeg";
          } else {
            primaryBytes = sourceBytes;
            primaryContentType = contentType;
          }
        } else {
          primaryImage =
              needsResize ? resizeProgressive(upright, maxLongEdge, preservePng) : upright;
          primaryWidth = primaryImage.getWidth();
          primaryHeight = primaryImage.getHeight();
          if (preservePng) {
            primaryBytes = encodePng(primaryImage);
            primaryContentType = "image/png";
          } else {
            primaryBytes = encodeJpeg(primaryImage, primaryQuality);
            primaryContentType = "image/jpeg";
          }
        }
      }

      if (!includeThumbnail) {
        return new NormalizedImageResult(
            primaryBytes, primaryContentType, primaryWidth, primaryHeight, null, null);
      }

      BufferedImage thumbSource =
          primaryImage != null
                  && Math.max(primaryImage.getWidth(), primaryImage.getHeight())
                      >= effective.thumbnailLongEdge()
              ? primaryImage
              : upright;
      int thumbSourceLongEdge = Math.max(thumbSource.getWidth(), thumbSource.getHeight());
      thumbImage =
          thumbSourceLongEdge > effective.thumbnailLongEdge()
              ? resizeProgressive(thumbSource, effective.thumbnailLongEdge(), preservePng)
              : thumbSource;

      byte[] thumbnailBytes;
      String thumbnailContentType;
      if (preservePng) {
        thumbnailBytes = encodePng(thumbImage);
        thumbnailContentType = "image/png";
      } else {
        thumbnailBytes = encodeJpeg(thumbImage, thumbQuality);
        thumbnailContentType = "image/jpeg";
      }

      return new NormalizedImageResult(
          primaryBytes,
          primaryContentType,
          primaryWidth,
          primaryHeight,
          thumbnailBytes,
          thumbnailContentType);
    } finally {
      if (thumbImage != null && thumbImage != primaryImage && thumbImage != upright) {
        thumbImage.flush();
      }
      if (primaryImage != null && primaryImage != upright) {
        primaryImage.flush();
      }
      if (upright != null && upright != sourceImage) {
        upright.flush();
      }
      sourceImage.flush();
    }
  }

  /**
   * Optimizes an image before embedding it into an HTML/PDF report so large images do not bloat PDF
   * byte size or OpenHTMLtoPDF heap usage.
   */
  public static PdfImageResult normalizeForPdf(
      byte[] sourceBytes, String contentType, MediaCompressionPolicy policy) {
    MediaCompressionPolicy effective = policy != null ? policy : MediaCompressionPolicy.defaults();
    return normalizeForPdf(
        sourceBytes, contentType, effective.pdfImageMaxLongEdge(), effective.pdfImageJpegQuality());
  }

  /**
   * Optimizes an image before embedding it into an HTML/PDF report so large images do not bloat PDF
   * byte size or OpenHTMLtoPDF heap usage.
   */
  public static PdfImageResult normalizeForPdf(
      byte[] sourceBytes, String contentType, int maxLongEdge, int jpegQualityPct) {
    if (sourceBytes == null || sourceBytes.length == 0) {
      return new PdfImageResult(sourceBytes, contentType);
    }
    int boundedEdge = Math.max(240, maxLongEdge);
    float quality = clampQuality(jpegQualityPct);
    int orientation =
        "image/jpeg".equalsIgnoreCase(contentType)
            ? ExifMetadataSupport.extractOrientation(sourceBytes)
            : 1;
    boolean requiresFormatConversion =
        "image/webp".equalsIgnoreCase(contentType) || "image/tiff".equalsIgnoreCase(contentType);

    DecodedImage decoded;
    try {
      decoded = decodeBounded(sourceBytes, boundedEdge);
    } catch (IOException | RuntimeException ex) {
      return new PdfImageResult(sourceBytes, contentType);
    }
    if (decoded == null) {
      return new PdfImageResult(sourceBytes, contentType);
    }

    BufferedImage sourceImage = decoded.image();
    BufferedImage upright = null;
    BufferedImage scaled = null;
    try {
      upright = applyExifOrientation(sourceImage, orientation);
      int longEdge = Math.max(upright.getWidth(), upright.getHeight());
      boolean preservePng = hasTransparentPixels(upright);
      boolean resized = longEdge > boundedEdge;
      scaled = resized ? resizeProgressive(upright, boundedEdge, preservePng) : upright;

      byte[] encoded = preservePng ? encodePng(scaled) : encodeJpeg(scaled, quality);
      String outType = preservePng ? "image/png" : "image/jpeg";
      if (resized
          || orientation != 1
          || requiresFormatConversion
          || encoded.length < sourceBytes.length) {
        return new PdfImageResult(encoded, outType);
      }
      return new PdfImageResult(sourceBytes, contentType);
    } catch (IOException | RuntimeException ex) {
      return new PdfImageResult(sourceBytes, contentType);
    } finally {
      if (scaled != null && scaled != upright) {
        scaled.flush();
      }
      if (upright != null && upright != sourceImage) {
        upright.flush();
      }
      sourceImage.flush();
    }
  }

  private record DecodedImage(BufferedImage image, int originalWidth, int originalHeight) {}

  private static DecodedImage decodeBounded(byte[] sourceBytes, int targetMaxEdge)
      throws IOException {
    try (ImageInputStream iis =
        ImageIO.createImageInputStream(new ByteArrayInputStream(sourceBytes))) {
      if (iis == null) {
        return null;
      }
      Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
      if (!readers.hasNext()) {
        return null;
      }
      ImageReader reader = readers.next();
      try {
        reader.setInput(iis, true, true);
        int origW = reader.getWidth(0);
        int origH = reader.getHeight(0);
        if (origW <= 0 || origH <= 0) {
          return null;
        }
        int origMax = Math.max(origW, origH);
        int subsample = 1;
        if (targetMaxEdge > 0
            && targetMaxEdge < Integer.MAX_VALUE / 4
            && origMax > targetMaxEdge * 2) {
          subsample = Math.max(1, origMax / (targetMaxEdge * 2));
        }

        BufferedImage decoded;
        if (subsample > 1) {
          try {
            ImageReadParam param = reader.getDefaultReadParam();
            param.setSourceSubsampling(subsample, subsample, 0, 0);
            decoded = reader.read(0, param);
          } catch (IOException | RuntimeException subEx) {
            iis.seek(0);
            reader.setInput(iis, true, true);
            decoded = reader.read(0);
          }
        } else {
          decoded = reader.read(0);
        }

        if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) {
          return null;
        }
        return new DecodedImage(decoded, origW, origH);
      } catch (IOException | RuntimeException ex) {
        return null;
      } finally {
        reader.dispose();
      }
    }
  }

  /**
   * Multi-step progressive downscaling (halving each intermediate step with BILINEAR, finishing
   * with BICUBIC) to prevent aliasing artifacts when shrinking high-resolution drone photos.
   */
  private static BufferedImage resizeProgressive(
      BufferedImage source, int maxEdge, boolean preserveAlpha) {
    int srcW = source.getWidth();
    int srcH = source.getHeight();
    double scale = (double) maxEdge / (double) Math.max(srcW, srcH);
    int targetW = Math.max(1, (int) Math.round(srcW * scale));
    int targetH = Math.max(1, (int) Math.round(srcH * scale));
    int targetType = preserveAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;

    BufferedImage current = source;
    int curW = srcW;
    int curH = srcH;

    while (curW / 2 > targetW || curH / 2 > targetH) {
      int nextW = Math.max(targetW, curW / 2);
      int nextH = Math.max(targetH, curH / 2);
      BufferedImage step =
          drawScaled(
              current,
              nextW,
              nextH,
              targetType,
              preserveAlpha,
              RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      if (current != source) {
        current.flush();
      }
      current = step;
      curW = nextW;
      curH = nextH;
    }

    BufferedImage finalTarget =
        drawScaled(
            current,
            targetW,
            targetH,
            targetType,
            preserveAlpha,
            RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    if (current != source) {
      current.flush();
    }
    return finalTarget;
  }

  private static BufferedImage drawScaled(
      BufferedImage source,
      int targetW,
      int targetH,
      int targetType,
      boolean preserveAlpha,
      Object interpolationHint) {
    BufferedImage target = new BufferedImage(targetW, targetH, targetType);
    Graphics2D g2d = target.createGraphics();
    try {
      g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolationHint);
      g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      if (!preserveAlpha) {
        g2d.setColor(Color.WHITE);
        g2d.fillRect(0, 0, targetW, targetH);
      }
      g2d.drawImage(source, 0, 0, targetW, targetH, null);
    } finally {
      g2d.dispose();
    }
    return target;
  }

  private static boolean hasTransparentPixels(BufferedImage image) {
    if (!image.getColorModel().hasAlpha()) {
      return false;
    }
    int w = image.getWidth();
    int h = image.getHeight();
    int[] row = new int[w];
    for (int y = 0; y < h; y++) {
      image.getRGB(0, y, w, 1, row, 0, w);
      for (int argb : row) {
        if (((argb >>> 24) & 0xFF) < 255) {
          return true;
        }
      }
    }
    return false;
  }

  private static BufferedImage applyExifOrientation(BufferedImage image, int orientation) {
    if (orientation <= 1 || orientation > 8) {
      return image;
    }
    int w = image.getWidth();
    int h = image.getHeight();
    AffineTransform tx = new AffineTransform();
    int targetW = w;
    int targetH = h;
    switch (orientation) {
      case 2 -> {
        tx.scale(-1.0, 1.0);
        tx.translate(-w, 0);
      }
      case 3 -> {
        tx.translate(w, h);
        tx.rotate(Math.PI);
      }
      case 4 -> {
        tx.scale(1.0, -1.0);
        tx.translate(0, -h);
      }
      case 5 -> {
        tx.rotate(-Math.PI / 2);
        tx.scale(-1.0, 1.0);
        targetW = h;
        targetH = w;
      }
      case 6 -> {
        tx.translate(h, 0);
        tx.rotate(Math.PI / 2);
        targetW = h;
        targetH = w;
      }
      case 7 -> {
        tx.scale(-1.0, 1.0);
        tx.translate(-h, 0);
        tx.translate(0, w);
        tx.rotate(3 * Math.PI / 2);
        targetW = h;
        targetH = w;
      }
      case 8 -> {
        tx.translate(0, w);
        tx.rotate(3 * Math.PI / 2);
        targetW = h;
        targetH = w;
      }
      default -> {
        return image;
      }
    }
    int type =
        image.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
    BufferedImage dst = new BufferedImage(targetW, targetH, type);
    Graphics2D g2d = dst.createGraphics();
    try {
      g2d.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      if (!image.getColorModel().hasAlpha()) {
        g2d.setColor(Color.WHITE);
        g2d.fillRect(0, 0, targetW, targetH);
      }
      g2d.transform(tx);
      g2d.drawImage(image, 0, 0, null);
    } finally {
      g2d.dispose();
    }
    return dst;
  }

  private static byte[] encodePng(BufferedImage image) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    if (!ImageIO.write(image, "png", out)) {
      throw new IOException("No PNG ImageIO writer is available");
    }
    return out.toByteArray();
  }

  private static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
    BufferedImage rgbImage = toRgb(image);
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
      if (!writers.hasNext()) {
        throw new IOException("No JPEG ImageIO writer is available");
      }
      ImageWriter writer = writers.next();
      try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
        writer.setOutput(ios);
        ImageWriteParam param = writer.getDefaultWriteParam();
        if (param.canWriteCompressed()) {
          param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
          param.setCompressionQuality(quality);
        }
        writer.write(null, new IIOImage(rgbImage, null, null), param);
      } finally {
        writer.dispose();
      }
      return out.toByteArray();
    } finally {
      if (rgbImage != image) {
        rgbImage.flush();
      }
    }
  }

  private static BufferedImage toRgb(BufferedImage image) {
    if (image.getType() == BufferedImage.TYPE_INT_RGB) {
      return image;
    }
    BufferedImage rgb =
        new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g2d = rgb.createGraphics();
    try {
      g2d.setColor(Color.WHITE);
      g2d.fillRect(0, 0, image.getWidth(), image.getHeight());
      g2d.drawImage(image, 0, 0, null);
    } finally {
      g2d.dispose();
    }
    return rgb;
  }

  private static float clampQuality(int qualityPct) {
    return Math.max(0.40f, Math.min(0.95f, qualityPct / 100.0f));
  }
}
