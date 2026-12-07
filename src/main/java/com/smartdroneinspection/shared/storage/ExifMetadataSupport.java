package com.smartdroneinspection.shared.storage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Pure-Java reader for JPEG EXIF APP1/TIFF metadata (orientation tag {@code 0x0112}, GPS
 * coordinates, and capture timestamp).
 */
public final class ExifMetadataSupport {

  private static final DateTimeFormatter EXIF_DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss");

  public record ExtractedExifMetadata(
      BigDecimal latitude, BigDecimal longitude, Instant captureTime) {}

  private record TiffSegment(
      int tiffBase, int tiffLength, boolean littleEndian, int ifd0Pos, int numEntries) {}

  private ExifMetadataSupport() {}

  /** Extracts GPS latitude/longitude and capture timestamp from JPEG EXIF headers, if present. */
  public static ExtractedExifMetadata extract(byte[] data) {
    try {
      TiffSegment tiff = findTiffSegment(data);
      if (tiff == null) {
        return null;
      }

      int gpsIfdOffset = -1;
      Instant captureTime = null;

      for (int i = 0; i < tiff.numEntries(); i++) {
        int entryPos = tiff.ifd0Pos() + 2 + (i * 12);
        if (entryPos + 12 > tiff.tiffBase() + tiff.tiffLength()) {
          break;
        }
        int tag = readUint16(data, entryPos, tiff.littleEndian());
        if (tag == 0x8825) {
          gpsIfdOffset = (int) readUint32(data, entryPos + 8, tiff.littleEndian());
        } else if (tag == 0x0132) {
          long valOffset = readUint32(data, entryPos + 8, tiff.littleEndian());
          captureTime = parseExifDate(data, tiff.tiffBase(), valOffset, tiff.tiffLength());
        }
      }

      if (gpsIfdOffset < 0 || gpsIfdOffset >= tiff.tiffLength()) {
        return captureTime != null ? new ExtractedExifMetadata(null, null, captureTime) : null;
      }

      int gpsIfdPos = tiff.tiffBase() + gpsIfdOffset;
      if (gpsIfdPos + 2 > tiff.tiffBase() + tiff.tiffLength()) {
        return captureTime != null ? new ExtractedExifMetadata(null, null, captureTime) : null;
      }

      int numGpsEntries = readUint16(data, gpsIfdPos, tiff.littleEndian());
      String latRef = null;
      double[] latValues = null;
      String lonRef = null;
      double[] lonValues = null;

      for (int i = 0; i < numGpsEntries; i++) {
        int entryPos = gpsIfdPos + 2 + (i * 12);
        if (entryPos + 12 > tiff.tiffBase() + tiff.tiffLength()) {
          break;
        }
        int tag = readUint16(data, entryPos, tiff.littleEndian());
        long valueOrOffset = readUint32(data, entryPos + 8, tiff.littleEndian());

        if (tag == 1) {
          latRef = new String(data, entryPos + 8, 1, StandardCharsets.US_ASCII);
        } else if (tag == 2) {
          latValues =
              readRationals(
                  data,
                  tiff.tiffBase(),
                  (int) valueOrOffset,
                  3,
                  tiff.littleEndian(),
                  tiff.tiffLength());
        } else if (tag == 3) {
          lonRef = new String(data, entryPos + 8, 1, StandardCharsets.US_ASCII);
        } else if (tag == 4) {
          lonValues =
              readRationals(
                  data,
                  tiff.tiffBase(),
                  (int) valueOrOffset,
                  3,
                  tiff.littleEndian(),
                  tiff.tiffLength());
        }
      }

      BigDecimal latitude = null;
      BigDecimal longitude = null;

      if (latValues != null && latValues.length == 3) {
        double lat = latValues[0] + (latValues[1] / 60.0) + (latValues[2] / 3600.0);
        if ("S".equalsIgnoreCase(latRef)) {
          lat = -lat;
        }
        if (lat >= -90.0 && lat <= 90.0) {
          latitude = BigDecimal.valueOf(lat).setScale(6, RoundingMode.HALF_UP);
        }
      }

      if (lonValues != null && lonValues.length == 3) {
        double lon = lonValues[0] + (lonValues[1] / 60.0) + (lonValues[2] / 3600.0);
        if ("W".equalsIgnoreCase(lonRef)) {
          lon = -lon;
        }
        if (lon >= -180.0 && lon <= 180.0) {
          longitude = BigDecimal.valueOf(lon).setScale(6, RoundingMode.HALF_UP);
        }
      }

      if (latitude != null && longitude != null) {
        return new ExtractedExifMetadata(latitude, longitude, captureTime);
      }

      return captureTime != null ? new ExtractedExifMetadata(null, null, captureTime) : null;
    } catch (Exception ignored) {
      return null;
    }
  }

  /** Reads the EXIF IFD0 Orientation tag (0x0112) from JPEG bytes, returning 1 when absent. */
  public static int extractOrientation(byte[] data) {
    try {
      TiffSegment tiff = findTiffSegment(data);
      if (tiff == null) {
        return 1;
      }
      for (int i = 0; i < tiff.numEntries(); i++) {
        int entryPos = tiff.ifd0Pos() + 2 + (i * 12);
        if (entryPos + 12 > tiff.tiffBase() + tiff.tiffLength()) {
          break;
        }
        int tag = readUint16(data, entryPos, tiff.littleEndian());
        if (tag == 0x0112) {
          int value = readUint16(data, entryPos + 8, tiff.littleEndian());
          return (value >= 1 && value <= 8) ? value : 1;
        }
      }
    } catch (Exception ignored) {
      return 1;
    }
    return 1;
  }

  private static TiffSegment findTiffSegment(byte[] data) {
    if (data == null || data.length < 12) {
      return null;
    }
    if ((data[0] & 0xFF) != 0xFF || (data[1] & 0xFF) != 0xD8) {
      return null;
    }
    int offset = 2;
    while (offset < data.length - 4) {
      if ((data[offset] & 0xFF) != 0xFF) {
        break;
      }
      int marker = data[offset + 1] & 0xFF;
      offset += 2;
      if (marker == 0xDA || marker == 0xD9) {
        break;
      }
      int length = readUint16BE(data, offset);
      if (length < 2 || offset + length > data.length) {
        break;
      }
      if (marker == 0xE1 && offset + 8 <= data.length) {
        String header = new String(data, offset + 2, 4, StandardCharsets.US_ASCII);
        if ("Exif".equals(header) && data[offset + 6] == 0 && data[offset + 7] == 0) {
          return parseTiffHeader(data, offset + 8, length - 8);
        }
      }
      offset += length;
    }
    return null;
  }

  private static TiffSegment parseTiffHeader(byte[] data, int tiffBase, int tiffLength) {
    if (tiffLength < 8 || tiffBase + tiffLength > data.length) {
      return null;
    }
    boolean littleEndian;
    if (data[tiffBase] == 'I' && data[tiffBase + 1] == 'I') {
      littleEndian = true;
    } else if (data[tiffBase] == 'M' && data[tiffBase + 1] == 'M') {
      littleEndian = false;
    } else {
      return null;
    }
    if (readUint16(data, tiffBase + 2, littleEndian) != 42) {
      return null;
    }
    long ifd0Offset = readUint32(data, tiffBase + 4, littleEndian);
    if (ifd0Offset < 8 || ifd0Offset >= tiffLength) {
      return null;
    }
    int ifd0Pos = (int) (tiffBase + ifd0Offset);
    if (ifd0Pos + 2 > tiffBase + tiffLength) {
      return null;
    }
    int numEntries = readUint16(data, ifd0Pos, littleEndian);
    return new TiffSegment(tiffBase, tiffLength, littleEndian, ifd0Pos, numEntries);
  }

  private static double[] readRationals(
      byte[] data, int tiffBase, int offset, int count, boolean littleEndian, int tiffLength) {
    if (offset < 0 || count <= 0 || offset + (count * 8L) > tiffLength) {
      return null;
    }
    double[] result = new double[count];
    for (int i = 0; i < count; i++) {
      int pos = tiffBase + offset + (i * 8);
      long numerator = readUint32(data, pos, littleEndian);
      long denominator = readUint32(data, pos + 4, littleEndian);
      result[i] = denominator == 0 ? 0 : (double) numerator / (double) denominator;
    }
    return result;
  }

  private static Instant parseExifDate(byte[] data, int tiffBase, long offset, int tiffLength) {
    if (offset < 0 || offset + 19 > tiffLength) {
      return null;
    }
    try {
      String dateStr = new String(data, (int) (tiffBase + offset), 19, StandardCharsets.US_ASCII);
      LocalDateTime ldt = LocalDateTime.parse(dateStr, EXIF_DATE_TIME);
      return ldt.toInstant(ZoneOffset.UTC);
    } catch (Exception ignored) {
      return null;
    }
  }

  private static int readUint16BE(byte[] data, int offset) {
    return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
  }

  private static int readUint16(byte[] data, int offset, boolean littleEndian) {
    if (littleEndian) {
      return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }
    return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
  }

  private static long readUint32(byte[] data, int offset, boolean littleEndian) {
    if (littleEndian) {
      return (data[offset] & 0xFFL)
          | ((data[offset + 1] & 0xFFL) << 8)
          | ((data[offset + 2] & 0xFFL) << 16)
          | ((data[offset + 3] & 0xFFL) << 24);
    }
    return ((data[offset] & 0xFFL) << 24)
        | ((data[offset + 1] & 0xFFL) << 16)
        | ((data[offset + 2] & 0xFFL) << 8)
        | (data[offset + 3] & 0xFFL);
  }
}
