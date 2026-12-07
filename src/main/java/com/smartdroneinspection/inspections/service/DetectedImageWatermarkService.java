package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.inspections.domain.Evidence;
import com.smartdroneinspection.inspections.domain.Finding;
import com.smartdroneinspection.inspections.repository.EvidenceRepository;
import com.smartdroneinspection.inspections.repository.FindingRepository;
import com.smartdroneinspection.shared.exception.BusinessException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Generates an on-demand stamped PNG copy of a finding's evidence image bearing GPS coordinates,
 * capture timestamp, and optional defect bounding box without mutating original MinIO objects.
 */
@Service
public class DetectedImageWatermarkService {

  private static final ZoneId DISPLAY_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter STAMP_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC+7'", Locale.ROOT)
          .withZone(DISPLAY_ZONE);
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final FindingRepository findings;
  private final EvidenceRepository evidence;
  private final EvidenceService evidenceService;

  public DetectedImageWatermarkService(
      FindingRepository findings, EvidenceRepository evidence, EvidenceService evidenceService) {
    this.findings = findings;
    this.evidence = evidence;
    this.evidenceService = evidenceService;
  }

  @Transactional(readOnly = true)
  public StampedImage renderStampedFindingImage(UUID actorId, UUID inspectionId, UUID findingId) {
    evidenceService.requireInspectionInScope(actorId, inspectionId);
    Finding finding =
        findings
            .findByIdAndInspectionId(findingId, inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "FINDING_NOT_FOUND", "Finding not found"));
    if (finding.getEvidenceId() == null) {
      throw new BusinessException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "FINDING_NO_EVIDENCE",
          "Finding has no linked image evidence");
    }
    Evidence ev =
        evidence
            .findByIdAndInspectionId(finding.getEvidenceId(), inspectionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND, "EVIDENCE_NOT_FOUND", "Evidence not found"));
    if (!ev.isImage()) {
      throw new BusinessException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "EVIDENCE_NOT_IMAGE",
          "Stamped export only supports image evidence");
    }

    byte[] rawBytes;
    try (InputStream in = evidenceService.readForAnalysis(inspectionId, ev.getId()).stream()) {
      rawBytes = in.readAllBytes();
    } catch (IOException ex) {
      throw new BusinessException(
          HttpStatus.BAD_GATEWAY, "EVIDENCE_STORAGE_UNAVAILABLE", "Evidence storage unavailable");
    }

    byte[] stampedBytes = stampImage(rawBytes, finding, ev);
    String baseName = stripExtension(ev.getFileName());
    return new StampedImage(stampedBytes, baseName + "-stamped.png", "image/png");
  }

  static byte[] stampImage(byte[] imageBytes, Finding finding, Evidence ev) {
    BufferedImage source;
    try {
      source = ImageIO.read(new ByteArrayInputStream(imageBytes));
    } catch (IOException ex) {
      return imageBytes;
    }
    if (source == null) {
      return imageBytes;
    }

    int width = source.getWidth();
    int height = source.getHeight();
    BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = canvas.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.drawImage(source, 0, 0, null);

      drawBoundingBox(g, finding, width, height);
      drawBottomWatermarkBar(g, finding, ev, width, height);
    } finally {
      g.dispose();
    }

    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      ImageIO.write(canvas, "png", out);
      return out.toByteArray();
    } catch (IOException ex) {
      return imageBytes;
    }
  }

  private static void drawBoundingBox(Graphics2D g, Finding finding, int width, int height) {
    PixelRect rect = parseBoundingBox(finding.getBoundingBox(), width, height);
    if (rect == null) return;

    int strokePx = Math.max(2, Math.round(Math.min(width, height) / 260f));
    g.setColor(new Color(220, 38, 38));
    g.setStroke(new BasicStroke(strokePx));
    g.drawRect(rect.x(), rect.y(), rect.w(), rect.h());

    int fontSize = Math.max(12, Math.min(22, Math.round(height / 42f)));
    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, fontSize));
    String tag =
        (finding.getFindingCode() != null ? finding.getFindingCode() : "F")
            + " · "
            + (finding.getDefectLabel() != null ? finding.getDefectLabel() : "Defect");
    FontMetrics fm = g.getFontMetrics();
    int pad = 6;
    int pillW = fm.stringWidth(tag) + pad * 2;
    int pillH = fm.getHeight() + 4;
    int pillX = Math.max(0, Math.min(rect.x(), width - pillW));
    int pillY = rect.y() >= pillH ? rect.y() - pillH : Math.min(rect.y() + 2, height - pillH);

    g.setColor(new Color(220, 38, 38, 225));
    g.fillRect(pillX, pillY, pillW, pillH);
    g.setColor(Color.WHITE);
    g.drawString(tag, pillX + pad, pillY + fm.getAscent() + 2);
  }

  private static void drawBottomWatermarkBar(
      Graphics2D g, Finding finding, Evidence ev, int width, int height) {
    int barHeight = Math.max(30, Math.min(54, Math.round(height * 0.065f)));
    int fontSize = Math.max(11, Math.min(18, Math.round(barHeight * 0.44f)));
    g.setColor(new Color(15, 23, 42, 210));
    g.fillRect(0, height - barHeight, width, barHeight);

    String gpsPart =
        ev.getLatitude() != null && ev.getLongitude() != null
            ? String.format(
                Locale.ROOT,
                "GPS %.6f, %.6f",
                ev.getLatitude().doubleValue(),
                ev.getLongitude().doubleValue())
            : "GPS N/A";
    Instant ts = ev.getCaptureTime() != null ? ev.getCaptureTime() : ev.getCreatedAt();
    String timePart = ts != null ? STAMP_TIME.format(ts) : "Time N/A";
    String defectPart =
        (finding.getFindingCode() != null ? finding.getFindingCode() : "")
            + (finding.getDefectLabel() != null ? " " + finding.getDefectLabel() : "");
    String stamp =
        gpsPart + "  |  " + timePart + (defectPart.isBlank() ? "" : "  |  " + defectPart.trim());

    g.setFont(new Font(Font.MONOSPACED, Font.BOLD, fontSize));
    g.setColor(Color.WHITE);
    FontMetrics fm = g.getFontMetrics();
    int baseline = height - barHeight + ((barHeight - fm.getHeight()) / 2) + fm.getAscent();
    g.drawString(stamp, 12, baseline);
  }

  static PixelRect parseBoundingBox(String json, int width, int height) {
    if (json == null || json.isBlank() || width <= 0 || height <= 0) return null;
    try {
      JsonNode node = OBJECT_MAPPER.readTree(json);
      if (!node.isObject()) return null;
      double rx;
      double ry;
      double rw;
      double rh;
      if (node.has("x") && node.has("y") && node.has("width") && node.has("height")) {
        rx = node.get("x").asDouble();
        ry = node.get("y").asDouble();
        rw = node.get("width").asDouble();
        rh = node.get("height").asDouble();
      } else if (node.has("xMin") && node.has("yMin") && node.has("xMax") && node.has("yMax")) {
        rx = node.get("xMin").asDouble();
        ry = node.get("yMin").asDouble();
        rw = node.get("xMax").asDouble() - rx;
        rh = node.get("yMax").asDouble() - ry;
      } else {
        return null;
      }
      boolean normalized = rx <= 1.0 && ry <= 1.0 && rw <= 1.0 && rh <= 1.0;
      int px = (int) Math.round(normalized ? rx * width : rx);
      int py = (int) Math.round(normalized ? ry * height : ry);
      int pw = (int) Math.round(normalized ? rw * width : rw);
      int ph = (int) Math.round(normalized ? rh * height : rh);
      if (pw <= 1 || ph <= 1) return null;
      px = Math.max(0, Math.min(px, width - 2));
      py = Math.max(0, Math.min(py, height - 2));
      pw = Math.max(2, Math.min(pw, width - px));
      ph = Math.max(2, Math.min(ph, height - py));
      return new PixelRect(px, py, pw, ph);
    } catch (Exception ex) {
      return null;
    }
  }

  private static String stripExtension(String fileName) {
    if (fileName == null || fileName.isBlank()) return "finding";
    int dot = fileName.lastIndexOf('.');
    return dot > 0 ? fileName.substring(0, dot) : fileName;
  }

  record PixelRect(int x, int y, int w, int h) {}

  public record StampedImage(byte[] bytes, String fileName, String contentType) {}
}
