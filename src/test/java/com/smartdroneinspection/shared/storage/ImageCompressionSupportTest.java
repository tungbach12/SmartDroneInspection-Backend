package com.smartdroneinspection.shared.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Base64;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImageCompressionSupportTest {

  private static final byte[] OPAQUE_WEBP =
      Base64.getDecoder()
          .decode(
              "UklGRk4AAABXRUJQVlA4IEIAAAAwAwCdASpAACAAPpFIn0ulpCKhpAgAsBIJZwAAH7YI6NAAAP71WL//+5wP/9nA//2cD+Ov/16pa5Oj+WlzaCgAAAA=");

  private static final byte[] ALPHA_WEBP =
      Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvH8AHEAcQERGIiP4HAA==");

  @Test
  void resizesOversizedJpegTo1920AndCreates480Thumbnail() throws Exception {
    byte[] source = createJpegBytes(3200, 1600);

    ImageCompressionSupport.NormalizedImageResult normalized =
        ImageCompressionSupport.normalize(source, "image/jpeg");

    assertThat(normalized).isNotNull();
    assertThat(normalized.width()).isEqualTo(1920);
    assertThat(normalized.height()).isEqualTo(960);
    assertThat(normalized.primaryContentType()).isEqualTo("image/jpeg");
    assertThat(normalized.thumbnailContentType()).isEqualTo("image/jpeg");

    BufferedImage primary = ImageIO.read(new ByteArrayInputStream(normalized.primaryBytes()));
    BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(normalized.thumbnailBytes()));
    assertThat(primary.getWidth()).isEqualTo(1920);
    assertThat(primary.getHeight()).isEqualTo(960);
    assertThat(thumb.getWidth()).isEqualTo(480);
    assertThat(thumb.getHeight()).isEqualTo(240);
  }

  @Test
  void appliesExifOrientationAndResetsDimensionOrderingForRotatedCapture() throws Exception {
    byte[] rawJpeg = createJpegBytes(400, 200);
    byte[] withOrientation6 = prependExifOrientation(rawJpeg, 6);

    assertThat(ExifMetadataSupport.extractOrientation(withOrientation6)).isEqualTo(6);

    ImageCompressionSupport.NormalizedImageResult normalized =
        ImageCompressionSupport.normalize(withOrientation6, "image/jpeg");

    assertThat(normalized).isNotNull();
    assertThat(normalized.width()).isEqualTo(200);
    assertThat(normalized.height()).isEqualTo(400);
    assertThat(ExifMetadataSupport.extractOrientation(normalized.primaryBytes())).isEqualTo(1);
    BufferedImage primary = ImageIO.read(new ByteArrayInputStream(normalized.primaryBytes()));
    assertThat(primary.getWidth()).isEqualTo(200);
    assertThat(primary.getHeight()).isEqualTo(400);
  }

  @Test
  void preservesPngAlphaWhenNormalizingOversizedPng() throws Exception {
    BufferedImage image = new BufferedImage(2400, 1200, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setColor(new Color(0, 0, 0, 0));
      g.fillRect(0, 0, 2400, 1200);
      g.setColor(new Color(220, 40, 40, 255));
      g.fillRect(600, 300, 1200, 600);
    } finally {
      g.dispose();
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);

    ImageCompressionSupport.NormalizedImageResult normalized =
        ImageCompressionSupport.normalize(out.toByteArray(), "image/png");

    assertThat(normalized).isNotNull();
    assertThat(normalized.primaryContentType()).isEqualTo("image/png");
    assertThat(normalized.thumbnailContentType()).isEqualTo("image/png");
    assertThat(normalized.width()).isEqualTo(1920);
    assertThat(normalized.height()).isEqualTo(960);

    BufferedImage primary = ImageIO.read(new ByteArrayInputStream(normalized.primaryBytes()));
    assertThat((primary.getRGB(5, 5) >>> 24) & 0xFF).isZero();
    BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(normalized.thumbnailBytes()));
    assertThat(thumb.getWidth()).isEqualTo(480);
    assertThat((thumb.getRGB(2, 2) >>> 24) & 0xFF).isZero();
  }

  @Test
  void keepsSmallImagePrimaryBytesIntactWhileCreatingThumbnail() throws Exception {
    BufferedImage image = new BufferedImage(120, 80, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    byte[] source = out.toByteArray();

    ImageCompressionSupport.NormalizedImageResult normalized =
        ImageCompressionSupport.normalize(source, "image/png");

    assertThat(normalized).isNotNull();
    assertThat(normalized.primaryBytes()).isSameAs(source);
    assertThat(normalized.width()).isEqualTo(120);
    assertThat(normalized.height()).isEqualTo(80);
    assertThat(normalized.thumbnailBytes()).isNotEmpty();
  }

  @Test
  void convertsWebpAndTiffToBrowserSafeFormats() throws Exception {
    ImageCompressionSupport.NormalizedImageResult opaqueWebp =
        ImageCompressionSupport.normalize(OPAQUE_WEBP, "image/webp");
    assertThat(opaqueWebp).isNotNull();
    assertThat(opaqueWebp.primaryContentType()).isEqualTo("image/jpeg");
    assertThat(opaqueWebp.width()).isEqualTo(64);
    assertThat(opaqueWebp.height()).isEqualTo(32);

    ImageCompressionSupport.NormalizedImageResult alphaWebp =
        ImageCompressionSupport.normalize(ALPHA_WEBP, "image/webp");
    assertThat(alphaWebp).isNotNull();
    assertThat(alphaWebp.primaryContentType()).isEqualTo("image/png");

    BufferedImage tiffImg = new BufferedImage(600, 300, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream tiffOut = new ByteArrayOutputStream();
    assertThat(ImageIO.write(tiffImg, "tiff", tiffOut)).isTrue();
    ImageCompressionSupport.NormalizedImageResult tiff =
        ImageCompressionSupport.normalize(tiffOut.toByteArray(), "image/tiff");
    assertThat(tiff).isNotNull();
    assertThat(tiff.primaryContentType()).isEqualTo("image/jpeg");
    assertThat(tiff.width()).isEqualTo(600);
    assertThat(tiff.height()).isEqualTo(300);
  }

  @Test
  void reencodesHeavyOpaquePngUnderFullHdWhenAboveThresholdAndSmaller() throws Exception {
    BufferedImage noisy = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_RGB);
    Random rng = new Random(42);
    for (int y = 0; y < 800; y++) {
      for (int x = 0; x < 1200; x++) {
        int r = rng.nextInt(256);
        int g = rng.nextInt(256);
        int b = rng.nextInt(256);
        noisy.setRGB(x, y, (r << 16) | (g << 8) | b);
      }
    }
    ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
    ImageIO.write(noisy, "png", pngOut);
    byte[] source = pngOut.toByteArray();
    assertThat(source.length).isGreaterThan(500 * 1024);

    ImageCompressionSupport.NormalizedImageResult normalized =
        ImageCompressionSupport.normalize(source, "image/png");

    assertThat(normalized).isNotNull();
    assertThat(normalized.primaryContentType()).isEqualTo("image/jpeg");
    assertThat(normalized.primaryBytes().length).isLessThan(source.length);
  }

  @Test
  void respectsCustomPolicyAndCompressionDisabledSwitch() throws Exception {
    byte[] source = createJpegBytes(4000, 2000);

    MediaCompressionPolicy customPolicy =
        new MediaCompressionPolicy(
            true, 1280, 75, 250, 320, 70, 800, 75, true, 1280, 720, 26, "fast", 96);
    ImageCompressionSupport.NormalizedImageResult resized =
        ImageCompressionSupport.normalize(source, "image/jpeg", customPolicy);
    assertThat(resized).isNotNull();
    assertThat(resized.width()).isEqualTo(1280);
    assertThat(resized.height()).isEqualTo(640);
    BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(resized.thumbnailBytes()));
    assertThat(thumb.getWidth()).isEqualTo(320);

    MediaCompressionPolicy disabledPolicy =
        new MediaCompressionPolicy(
            false, 1280, 75, 250, 320, 70, 800, 75, false, 1280, 720, 26, "fast", 96);
    ImageCompressionSupport.NormalizedImageResult untouched =
        ImageCompressionSupport.normalize(source, "image/jpeg", disabledPolicy);
    assertThat(untouched).isNotNull();
    assertThat(untouched.primaryBytes()).isSameAs(source);
    assertThat(untouched.width()).isEqualTo(4000);
    assertThat(untouched.height()).isEqualTo(2000);
    assertThat(untouched.thumbnailBytes()).isNotEmpty();
  }

  @Test
  void normalizesImagesForPdfWithinConfiguredBounds() throws Exception {
    byte[] source = createJpegBytes(1920, 960);

    ImageCompressionSupport.PdfImageResult pdfImage =
        ImageCompressionSupport.normalizeForPdf(
            source, "image/jpeg", MediaCompressionPolicy.defaults());

    BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(pdfImage.bytes()));
    assertThat(pdfImage.contentType()).isEqualTo("image/jpeg");
    assertThat(decoded.getWidth()).isEqualTo(1024);
    assertThat(decoded.getHeight()).isEqualTo(512);
  }

  @Test
  void normalizesFileNameExtensionsOnlyWhenTargetMimeTypeRequiresIt() {
    assertThat(ImageCompressionSupport.normalizeFileNameExtension("facade.webp", "image/jpeg"))
        .isEqualTo("facade.jpg");
    assertThat(ImageCompressionSupport.normalizeFileNameExtension("facade.TIFF", "image/png"))
        .isEqualTo("facade.png");
    assertThat(ImageCompressionSupport.normalizeFileNameExtension("drone.JPEG", "image/jpeg"))
        .isEqualTo("drone.JPEG");
    assertThat(ImageCompressionSupport.normalizeFileNameExtension("noext", "image/png"))
        .isEqualTo("noext.png");
    assertThat(ImageCompressionSupport.normalizeFileNameExtension("dir.v1/noext", "image/jpeg"))
        .isEqualTo("dir.v1/noext.jpg");
    assertThat(
            ImageCompressionSupport.normalizeFileNameExtension("contract.pdf", "application/pdf"))
        .isEqualTo("contract.pdf");
  }

  @Test
  void optimizesChatImagesBestEffortWhileLeavingStubsAndNonImagesUntouched() throws Exception {
    byte[] oversized = createJpegBytes(3000, 1500);
    ImageCompressionSupport.OptimizedImage optimized =
        ImageCompressionSupport.optimizeChatImageIfDecodable(
            oversized, "image/jpeg", MediaCompressionPolicy.defaults());
    BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(optimized.bytes()));
    assertThat(optimized.contentType()).isEqualTo("image/jpeg");
    assertThat(decoded.getWidth()).isEqualTo(1920);
    assertThat(decoded.getHeight()).isEqualTo(960);

    byte[] pngStub = new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    ImageCompressionSupport.OptimizedImage stubResult =
        ImageCompressionSupport.optimizeChatImageIfDecodable(
            pngStub, "image/png", MediaCompressionPolicy.defaults());
    assertThat(stubResult.bytes()).isSameAs(pngStub);
    assertThat(stubResult.contentType()).isEqualTo("image/png");

    ImageCompressionSupport.OptimizedImage smallWebp =
        ImageCompressionSupport.optimizeChatImageIfDecodable(
            OPAQUE_WEBP, "image/webp", MediaCompressionPolicy.defaults());
    assertThat(smallWebp.bytes()).isSameAs(OPAQUE_WEBP);
    assertThat(smallWebp.contentType()).isEqualTo("image/webp");
  }

  @Test
  void returnsNullForCorruptInput() throws Exception {
    assertThat(ImageCompressionSupport.normalize(new byte[] {1, 2, 3, 4}, "image/jpeg")).isNull();
    assertThat(ImageCompressionSupport.normalize(new byte[0], "image/png")).isNull();
    assertThat(
            ImageCompressionSupport.optimizeImage(
                new byte[] {1, 2, 3, 4}, "image/png", MediaCompressionPolicy.defaults()))
        .isNull();
  }

  private static byte[] createJpegBytes(int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setColor(new Color(40, 110, 190));
      g.fillRect(0, 0, width / 2, height);
      g.setColor(new Color(220, 160, 40));
      g.fillRect(width / 2, 0, width / 2, height);
    } finally {
      g.dispose();
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpeg", out);
    return out.toByteArray();
  }

  private static byte[] prependExifOrientation(byte[] jpegBytes, int orientation) {
    ByteBuffer tiff = ByteBuffer.allocate(8 + 2 + 12 + 4).order(ByteOrder.LITTLE_ENDIAN);
    tiff.put((byte) 'I').put((byte) 'I');
    tiff.putShort((short) 42);
    tiff.putInt(8);
    tiff.putShort((short) 1);
    tiff.putShort((short) 0x0112);
    tiff.putShort((short) 3);
    tiff.putInt(1);
    tiff.putShort((short) orientation);
    tiff.putShort((short) 0);
    tiff.putInt(0);
    byte[] tiffBytes = tiff.array();

    int app1PayloadLength = 2 + 6 + tiffBytes.length;
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(0xFF);
    out.write(0xD8);
    out.write(0xFF);
    out.write(0xE1);
    out.write((app1PayloadLength >>> 8) & 0xFF);
    out.write(app1PayloadLength & 0xFF);
    out.writeBytes(new byte[] {'E', 'x', 'i', 'f', 0, 0});
    out.writeBytes(tiffBytes);
    out.write(jpegBytes, 2, jpegBytes.length - 2);
    return out.toByteArray();
  }
}
