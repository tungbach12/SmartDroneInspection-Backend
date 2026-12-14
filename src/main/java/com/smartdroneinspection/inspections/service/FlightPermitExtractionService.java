package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.inspections.api.dto.response.FlightPermitExtractionResponse;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.shared.api.FlightPermitVisionPort;
import com.smartdroneinspection.shared.api.FlightPermitVisionPort.ExtractedPermit;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Fast advisory extractor for Step 1 regulatory flight permits (Decree 288/2025 Mau 11 & CAAV).
 * Embedded PDF text runs first and skips slow page rendering and Vision calls whenever all fields
 * are already legible.
 */
@Service
public class FlightPermitExtractionService {

  private static final Logger log = LoggerFactory.getLogger(FlightPermitExtractionService.class);
  private static final DateTimeFormatter LOCAL_DATETIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

  private static final Pattern PERMIT_HEADER_LINE =
      Pattern.compile(
          "(?im)^\\s*(?:số(?:\\s*(?:giấy\\s*phép|hiệu|gp))?|permit\\s*(?:no\\.?|number|#)?)\\s*[:.]?\\s*([^\\r\\n]{2,60})$");
  private static final Pattern PERMIT_CODE_TOKEN =
      Pattern.compile(
          "(?<![\\d/])(\\d{1,5}\\s*/\\s*(?:GP\\s*-\\s*)?(?:TC\\s*-\\s*QC|TC|GP|CAAV)(?:\\s*-\\s*\\d{2,4})?)\\b",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern LEGAL_CITATION_NOISE =
      Pattern.compile("(?:NĐ-CP|ND-CP|TT-|QH\\d+|NQ-)", Pattern.CASE_INSENSITIVE);
  private static final Pattern AUTHORITY_LABEL =
      Pattern.compile(
          "(?im)^\\s*(?:cơ\\s*quan\\s*cấp(?:\\s*phép)?|issuing\\s*authority)\\s*[:\\-]\\s*([^\\r\\n]{3,120})$");
  private static final Pattern CUC_TAC_CHIEN_BTTM =
      Pattern.compile(
          "cục\\s+tác\\s+chiến\\s*[-–—]\\s*bộ\\s+tổng\\s+tham\\s+mưu",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern STACKED_BTTM_CTC =
      Pattern.compile(
          "bộ\\s+tổng\\s+tham\\s+mưu\\s*(?:\\r?\\n|\\s)+cục\\s+tác\\s+chiến",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern CUC_HANG_KHONG =
      Pattern.compile(
          "cục\\s+hàng\\s+không\\s+việt\\s+nam", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern BO_QUOC_PHONG =
      Pattern.compile("bộ\\s+quốc\\s+phòng", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern VN_DATETIME_RANGE =
      Pattern.compile(
          "từ\\s+(\\d{1,2})\\s*[:h.]\\s*(\\d{2})\\s*(?:giờ\\s*)?(?:ngày\\s*)?(\\d{1,2}\\s*[/-]\\s*\\d{1,2}\\s*[/-]\\s*\\d{4})\\s*(?:đến|tới|[-–—])\\s*(\\d{1,2})\\s*[:h.]\\s*(\\d{2})\\s*(?:giờ\\s*)?(?:ngày\\s*)?(\\d{1,2}\\s*[/-]\\s*\\d{1,2}\\s*[/-]\\s*\\d{4})",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern VN_DATE_RANGE =
      Pattern.compile(
          "(?:thời\\s*gian\\s*bay|hiệu\\s*lực|valid(?:ity)?(?:\\s*window)?)[^\\r\\n]{0,60}?(?:từ|from)?\\s*(?:ngày\\s*)?(\\d{1,2}\\s*[/-]\\s*\\d{1,2}\\s*[/-]\\s*\\d{4})\\s*(?:đến|tới|[-–—]|to)\\s*(?:ngày\\s*)?(\\d{1,2}\\s*[/-]\\s*\\d{1,2}\\s*[/-]\\s*\\d{4})",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern ISO_DATETIME_RANGE =
      Pattern.compile(
          "(\\d{4}-\\d{2}-\\d{2})[T\\s]+(\\d{2}:\\d{2})(?::\\d{2})?\\s*(?:đến|tới|[-–—]|to)\\s*(\\d{4}-\\d{2}-\\d{2})[T\\s]+(\\d{2}:\\d{2})");

  private final UserAccess userAccess;
  private final InspectionRepository inspections;
  private final Optional<FlightPermitVisionPort> visionPort;

  public FlightPermitExtractionService(
      UserAccess userAccess,
      InspectionRepository inspections,
      Optional<FlightPermitVisionPort> visionPort) {
    this.userAccess = userAccess;
    this.inspections = inspections;
    this.visionPort = visionPort;
  }

  public FlightPermitExtractionResponse extract(
      UUID actorId, UUID inspectionId, MultipartFile file, String clientOcrText) {
    requireAssignedInspector(actorId, inspectionId);
    if (file == null) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "EMPTY_FILE", "Flight permit file must not be empty.");
    }
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException ex) {
      throw new BusinessException(
          HttpStatus.BAD_REQUEST, "UNREADABLE_FILE", "Could not read uploaded flight permit file.");
    }
    FlightPermitPolicy.ValidatedPermitFile validated =
        FlightPermitPolicy.validateFile(bytes, file.getContentType(), file.getOriginalFilename());
    boolean isPdf = "application/pdf".equals(validated.contentType());

    List<String> notices = new ArrayList<>();
    String pdfText = isPdf ? extractPdfText(bytes) : "";
    String textHint =
        !pdfText.isBlank() ? pdfText : (clientOcrText == null ? "" : clientOcrText.trim());
    ExtractedPermit textParsed = parseTextPermit(textHint);

    ExtractedPermit visionParsed = null;
    boolean visionSucceeded = false;
    if (!isComplete(textParsed) && visionPort.isPresent()) {
      byte[] visionImage = bytes;
      String visionType = validated.contentType();
      if (isPdf) {
        RenderedPage rendered = renderPdfFirstPage(bytes);
        if (rendered != null) {
          visionImage = rendered.bytes();
          visionType = rendered.contentType();
        } else {
          notices.add("Could not render PDF page for visual inspection; using extracted text.");
        }
      }
      if (!"application/pdf".equals(visionType)) {
        try {
          visionParsed = visionPort.get().extract(visionImage, visionType, textHint);
          visionSucceeded = true;
        } catch (IOException ex) {
          log.warn("Vision flight permit extraction degraded gracefully: {}", ex.getMessage());
          notices.add("Vision AI unavailable; applied fast text & OCR pattern matching.");
        }
      }
    }

    String permitNumber =
        firstNonBlank(
            visionParsed == null ? null : normalizePermitCode(visionParsed.permitNumber()),
            textParsed.permitNumber());
    String issuingAuthority =
        firstNonBlank(
            visionParsed == null ? null : normalizeAuthority(visionParsed.issuingAuthority()),
            textParsed.issuingAuthority());
    String validFrom =
        firstNonBlank(
            normalizeDateTime(
                visionParsed == null ? null : visionParsed.validFrom(), LocalTime.MIN),
            textParsed.validFrom());
    String validTo =
        firstNonBlank(
            normalizeDateTime(
                visionParsed == null ? null : visionParsed.validTo(), LocalTime.of(23, 59)),
            textParsed.validTo());

    List<String> extractedFields = new ArrayList<>();
    if (permitNumber != null) extractedFields.add("permitNumber");
    if (issuingAuthority != null) extractedFields.add("issuingAuthority");
    if (validFrom != null) extractedFields.add("validFrom");
    if (validTo != null) extractedFields.add("validTo");

    if (!isPdf && visionPort.isEmpty() && extractedFields.isEmpty()) {
      notices.add(
          "Could not extract permit fields from this image automatically. Please enter details manually or upload a digital PDF.");
    }

    String source =
        resolveSource(visionSucceeded, isPdf, !pdfText.isBlank(), !extractedFields.isEmpty());
    return new FlightPermitExtractionResponse(
        permitNumber,
        issuingAuthority,
        validFrom,
        validTo,
        visionPort.isPresent(),
        source,
        List.copyOf(extractedFields),
        List.copyOf(notices));
  }

  public static ExtractedPermit parseTextPermit(String rawText) {
    if (rawText == null || rawText.isBlank()) {
      return new ExtractedPermit(null, null, null, null);
    }
    String normalized = rawText.replace("\r\n", "\n").replace('\u00A0', ' ');
    String permitNumber = extractPermitNumber(normalized);
    String issuingAuthority = extractIssuingAuthority(normalized);
    String[] window = extractValidityWindow(normalized);
    return new ExtractedPermit(permitNumber, issuingAuthority, window[0], window[1]);
  }

  private static String extractPermitNumber(String text) {
    Matcher header = PERMIT_HEADER_LINE.matcher(text);
    while (header.find()) {
      String candidate = normalizePermitCode(header.group(1));
      if (candidate != null) {
        return candidate;
      }
    }
    Matcher token = PERMIT_CODE_TOKEN.matcher(text);
    while (token.find()) {
      String candidate = normalizePermitCode(token.group(1));
      if (candidate != null) {
        return candidate;
      }
    }
    return null;
  }

  private static String normalizePermitCode(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String cleaned = raw.trim().replaceAll("[\\s\\u00A0]+", " ");
    cleaned = cleaned.replaceAll("\\s*([/-])\\s*", "$1");
    cleaned = cleaned.replaceAll("[,.;:]+$", "").trim();
    if (cleaned.length() < 3 || cleaned.length() > 40) return null;
    if (!cleaned.chars().anyMatch(Character::isDigit)) return null;
    if (LEGAL_CITATION_NOISE.matcher(cleaned).find()) return null;
    if (cleaned.contains("...")) return null;
    return cleaned;
  }

  private static String extractIssuingAuthority(String text) {
    if (CUC_TAC_CHIEN_BTTM.matcher(text).find() || STACKED_BTTM_CTC.matcher(text).find()) {
      return "Cục Tác chiến - Bộ Tổng Tham mưu";
    }
    Matcher labeled = AUTHORITY_LABEL.matcher(text);
    if (labeled.find()) {
      String cleaned = normalizeAuthority(labeled.group(1));
      if (cleaned != null) return cleaned;
    }
    if (CUC_HANG_KHONG.matcher(text).find()) {
      return "Cục Hàng không Việt Nam";
    }
    if (Pattern.compile("cục\\s+tác\\s+chiến", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
        .matcher(text)
        .find()) {
      return "Cục Tác chiến - Bộ Tổng Tham mưu";
    }
    if (BO_QUOC_PHONG.matcher(text).find()) {
      return "Bộ Quốc phòng";
    }
    return null;
  }

  private static String normalizeAuthority(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String compact =
        raw.trim().replaceAll("[–—]", "-").replaceAll("\\s*-\\s*", " - ").replaceAll("\\s+", " ");
    if (compact.length() < 3 || compact.contains("...")) return null;
    return compact;
  }

  private static String[] extractValidityWindow(String text) {
    Matcher dt = VN_DATETIME_RANGE.matcher(text);
    if (dt.find()) {
      LocalDate startDate = parseDate(dt.group(3));
      LocalDate endDate = parseDate(dt.group(6));
      LocalTime startTime = parseTime(dt.group(1), dt.group(2));
      LocalTime endTime = parseTime(dt.group(4), dt.group(5));
      if (startDate != null && endDate != null && startTime != null && endTime != null) {
        LocalDateTime from = LocalDateTime.of(startDate, startTime);
        LocalDateTime to = LocalDateTime.of(endDate, endTime);
        if (to.isAfter(from)) {
          return new String[] {from.format(LOCAL_DATETIME), to.format(LOCAL_DATETIME)};
        }
      }
    }

    Matcher d = VN_DATE_RANGE.matcher(text);
    if (d.find()) {
      LocalDate startDate = parseDate(d.group(1));
      LocalDate endDate = parseDate(d.group(2));
      if (startDate != null && endDate != null) {
        LocalDateTime from = startDate.atStartOfDay();
        LocalDateTime to = endDate.atTime(23, 59);
        if (to.isAfter(from)) {
          return new String[] {from.format(LOCAL_DATETIME), to.format(LOCAL_DATETIME)};
        }
      }
    }

    Matcher iso = ISO_DATETIME_RANGE.matcher(text);
    if (iso.find()) {
      LocalDate startDate = parseIsoDate(iso.group(1));
      LocalDate endDate = parseIsoDate(iso.group(3));
      LocalTime startTime = parseClock(iso.group(2));
      LocalTime endTime = parseClock(iso.group(4));
      if (startDate != null && endDate != null && startTime != null && endTime != null) {
        LocalDateTime from = LocalDateTime.of(startDate, startTime);
        LocalDateTime to = LocalDateTime.of(endDate, endTime);
        if (to.isAfter(from)) {
          return new String[] {from.format(LOCAL_DATETIME), to.format(LOCAL_DATETIME)};
        }
      }
    }

    return new String[] {null, null};
  }

  private static LocalDate parseDate(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String compact = raw.replaceAll("\\s+", "");
    for (DateTimeFormatter fmt :
        List.of(DateTimeFormatter.ofPattern("d/M/yyyy"), DateTimeFormatter.ofPattern("d-M-yyyy"))) {
      try {
        return LocalDate.parse(compact, fmt);
      } catch (DateTimeParseException ignored) {
        // try next
      }
    }
    return null;
  }

  private static LocalDate parseIsoDate(String raw) {
    try {
      return LocalDate.parse(raw.trim());
    } catch (DateTimeParseException ex) {
      return null;
    }
  }

  private static LocalTime parseTime(String hourStr, String minStr) {
    try {
      int hour = Integer.parseInt(hourStr.trim());
      int minute = Integer.parseInt(minStr.trim());
      if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
      return LocalTime.of(hour, minute);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static LocalTime parseClock(String raw) {
    String[] parts = raw.trim().split(":");
    if (parts.length < 2) return null;
    return parseTime(parts[0], parts[1]);
  }

  private static String normalizeDateTime(String raw, LocalTime defaultTime) {
    if (raw == null || raw.isBlank()) return null;
    String trimmed = raw.trim();
    try {
      if (trimmed.length() == 10) {
        return LocalDate.parse(trimmed).atTime(defaultTime).format(LOCAL_DATETIME);
      }
      return LocalDateTime.parse(trimmed.substring(0, Math.min(trimmed.length(), 16)))
          .format(LOCAL_DATETIME);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static String extractPdfText(byte[] pdfBytes) {
    try (PDDocument doc = PDDocument.load(pdfBytes)) {
      if (doc.getNumberOfPages() <= 0) return "";
      PDFTextStripper stripper = new PDFTextStripper();
      stripper.setEndPage(Math.min(2, doc.getNumberOfPages()));
      String text = stripper.getText(doc);
      return text == null ? "" : text;
    } catch (IOException | RuntimeException ex) {
      return "";
    }
  }

  private static RenderedPage renderPdfFirstPage(byte[] pdfBytes) {
    try (PDDocument doc = PDDocument.load(pdfBytes)) {
      if (doc.getNumberOfPages() <= 0) return null;
      BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 130, ImageType.RGB);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      if (ImageIO.write(image, "jpg", out)) {
        return new RenderedPage(out.toByteArray(), "image/jpeg");
      }
      out.reset();
      if (ImageIO.write(image, "png", out)) {
        return new RenderedPage(out.toByteArray(), "image/png");
      }
      return null;
    } catch (IOException | RuntimeException ex) {
      return null;
    }
  }

  private void requireAssignedInspector(UUID actorId, UUID inspectionId) {
    userAccess
        .findActiveUser(actorId)
        .filter(actor -> actor.hasRole("INSPECTOR"))
        .orElseThrow(
            () ->
                new BusinessException(
                    HttpStatus.FORBIDDEN, "FORBIDDEN", "Active inspector account is required."));
    inspections
        .findAssignedByInspector(inspectionId, actorId)
        .orElseThrow(
            () ->
                new BusinessException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "Only the assigned inspector can extract flight permit fields."));
  }

  private static boolean isComplete(ExtractedPermit parsed) {
    return parsed.permitNumber() != null
        && parsed.issuingAuthority() != null
        && parsed.validFrom() != null
        && parsed.validTo() != null;
  }

  private static String resolveSource(
      boolean visionOk, boolean isPdf, boolean hasPdfText, boolean hasExtracted) {
    if (!hasExtracted) return "NONE";
    if (visionOk) return "VISION_AI";
    if (isPdf && hasPdfText) return "PDF_TEXT";
    return "OCR_TEXT";
  }

  private static String firstNonBlank(String... values) {
    for (String value : values) {
      if (value != null && !value.isBlank()) return value.trim();
    }
    return null;
  }

  private record RenderedPage(byte[] bytes, String contentType) {}
}
