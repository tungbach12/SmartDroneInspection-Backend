package com.smartdroneinspection.shared.storage;

import com.smartdroneinspection.shared.exception.BusinessException;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

/** Validates supported evidence formats from their declared media type and file signature. */
public final class EvidenceUploadValidator {

  public static final String DOCX_CONTENT_TYPE =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  private static final long MAX_SIZE_BYTES = 10L * 1024 * 1024;
  private static final byte[] PDF_SIGNATURE =
      "%PDF-".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
  private static final byte[] PNG_SIGNATURE =
      new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};

  private EvidenceUploadValidator() {}

  public static ValidatedUpload validate(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "A non-empty document is required");
    }
    if (file.getSize() > MAX_SIZE_BYTES) {
      throw new BusinessException(
          HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "Maximum document size is 10 MB");
    }
    byte[] content;
    try {
      content = file.getBytes();
    } catch (IOException ex) {
      throw new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Unreadable file");
    }
    String declaredType =
        file.getContentType() == null
            ? ""
            : file.getContentType().trim().toLowerCase(java.util.Locale.ROOT);
    boolean genericOrEmpty =
        declaredType.isEmpty() || declaredType.equals("application/octet-stream");
    String extension;
    String resolvedContentType;
    if (startsWith(content, PDF_SIGNATURE)
        && (genericOrEmpty
            || declaredType.equals("application/pdf")
            || declaredType.endsWith("/pdf"))) {
      extension = ".pdf";
      resolvedContentType = "application/pdf";
    } else if (startsWith(content, PNG_SIGNATURE)
        && (genericOrEmpty || declaredType.equals("image/png") || declaredType.endsWith("/png"))) {
      extension = ".png";
      resolvedContentType = "image/png";
    } else if (content.length >= 3
        && content[0] == (byte) 0xff
        && content[1] == (byte) 0xd8
        && content[2] == (byte) 0xff
        && (genericOrEmpty
            || declaredType.equals("image/jpeg")
            || declaredType.equals("image/jpg")
            || declaredType.endsWith("/jpeg")
            || declaredType.endsWith("/jpg"))) {
      extension = ".jpg";
      resolvedContentType = "image/jpeg";
    } else if (content.length >= 12
        && ascii(content, 0, "RIFF")
        && ascii(content, 8, "WEBP")
        && (genericOrEmpty
            || declaredType.equals("image/webp")
            || declaredType.endsWith("/webp"))) {
      extension = ".webp";
      resolvedContentType = "image/webp";
    } else {
      throw new BusinessException(
          HttpStatus.UNSUPPORTED_MEDIA_TYPE,
          "UNSUPPORTED_MEDIA_TYPE",
          "Allowed document types: png, jpeg, webp, pdf with matching file content");
    }
    return new ValidatedUpload(resolvedContentType, extension, content);
  }

  public static ValidatedUpload validateExtractionDocument(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "A non-empty document is required");
    }
    if (file.getSize() > MAX_SIZE_BYTES) {
      throw new BusinessException(
          HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "Maximum document size is 10 MB");
    }
    byte[] content;
    try {
      content = file.getBytes();
    } catch (IOException ex) {
      throw new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Unreadable file");
    }
    String declaredType =
        file.getContentType() == null
            ? ""
            : file.getContentType().trim().toLowerCase(java.util.Locale.ROOT);
    String originalName =
        file.getOriginalFilename() == null
            ? ""
            : file.getOriginalFilename().trim().toLowerCase(java.util.Locale.ROOT);
    boolean isDocxSignature =
        content.length >= 4
            && content[0] == 0x50
            && content[1] == 0x4B
            && content[2] == 0x03
            && content[3] == 0x04;
    if (isDocxSignature
        && hasZipEntry(content, "word/document.xml")
        && (originalName.endsWith(".docx")
            || declaredType.contains("wordprocessingml")
            || declaredType.isEmpty()
            || declaredType.equals("application/octet-stream")
            || declaredType.equals("application/zip"))) {
      return new ValidatedUpload(DOCX_CONTENT_TYPE, ".docx", content);
    }
    try {
      return validate(file);
    } catch (BusinessException ex) {
      if ("UNSUPPORTED_MEDIA_TYPE".equals(ex.code())) {
        throw new BusinessException(
            HttpStatus.UNSUPPORTED_MEDIA_TYPE,
            "UNSUPPORTED_MEDIA_TYPE",
            "Allowed document types: png, jpeg, webp, pdf, docx with matching file content");
      }
      throw ex;
    }
  }

  public static String contentType(String extension) {
    return switch (extension) {
      case "pdf" -> "application/pdf";
      case "png" -> "image/png";
      case "jpg" -> "image/jpeg";
      case "webp" -> "image/webp";
      case "docx" -> DOCX_CONTENT_TYPE;
      default -> throw new IllegalArgumentException("Unsupported evidence extension");
    };
  }

  private static boolean startsWith(byte[] content, byte[] signature) {
    if (content.length < signature.length) return false;
    for (int index = 0; index < signature.length; index++) {
      if (content[index] != signature[index]) return false;
    }
    return true;
  }

  private static boolean ascii(byte[] content, int offset, String expected) {
    if (content.length < offset + expected.length()) return false;
    for (int index = 0; index < expected.length(); index++) {
      if (content[offset + index] != expected.charAt(index)) return false;
    }
    return true;
  }

  private static boolean hasZipEntry(byte[] content, String expectedEntry) {
    try (java.util.zip.ZipInputStream zis =
        new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(content))) {
      java.util.zip.ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        if (expectedEntry.equals(entry.getName())) {
          return true;
        }
      }
      return false;
    } catch (IOException ex) {
      return false;
    }
  }

  public record ValidatedUpload(String contentType, String extension, byte[] content) {}
}
