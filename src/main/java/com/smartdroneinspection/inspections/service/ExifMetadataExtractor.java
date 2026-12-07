package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.shared.storage.ExifMetadataSupport;
import java.math.BigDecimal;
import java.time.Instant;

/** Extractor for EXIF GPS and capture timestamp from JPEG image bytes. */
public final class ExifMetadataExtractor {

  public record ExtractedMetadata(BigDecimal latitude, BigDecimal longitude, Instant captureTime) {}

  private ExifMetadataExtractor() {}

  public static ExtractedMetadata extract(byte[] data) {
    ExifMetadataSupport.ExtractedExifMetadata extracted = ExifMetadataSupport.extract(data);
    return extracted == null
        ? null
        : new ExtractedMetadata(
            extracted.latitude(), extracted.longitude(), extracted.captureTime());
  }

  /** Reads the EXIF IFD0 Orientation tag (0x0112) from JPEG bytes, returning 1 when absent. */
  public static int extractOrientation(byte[] data) {
    return ExifMetadataSupport.extractOrientation(data);
  }
}
