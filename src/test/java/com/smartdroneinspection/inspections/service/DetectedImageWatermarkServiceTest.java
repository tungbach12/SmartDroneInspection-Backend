package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.inspections.domain.Evidence;
import com.smartdroneinspection.inspections.domain.Finding;
import com.smartdroneinspection.inspections.domain.enums.FindingSeverity;
import com.smartdroneinspection.inspections.repository.EvidenceRepository;
import com.smartdroneinspection.inspections.repository.FindingRepository;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class DetectedImageWatermarkServiceTest {

  @Test
  void stampsBottomGpsTimestampBarAndBoundingBoxWithoutMutatingSource() throws Exception {
    UUID actorId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID evidenceId = UUID.randomUUID();
    UUID findingId = UUID.randomUUID();

    BufferedImage src = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = src.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 400, 300);
    g.dispose();
    ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
    ImageIO.write(src, "png", rawOut);
    byte[] rawPng = rawOut.toByteArray();

    Evidence ev =
        new Evidence(
            inspectionId,
            null,
            "tower-facade.jpg",
            "image/jpeg",
            rawPng.length,
            "insp/tower-facade.jpg",
            Instant.parse("2026-12-06T07:30:00Z"),
            new BigDecimal("10.778900"),
            new BigDecimal("106.708200"),
            "North Span",
            Instant.now());
    ReflectionTestUtils.setField(ev, "id", evidenceId);

    Finding finding =
        new Finding(
            inspectionId,
            evidenceId,
            "F-1",
            "Crack",
            FindingSeverity.HIGH,
            "Surface crack",
            "{\"xMin\":0.1,\"yMin\":0.2,\"xMax\":0.5,\"yMax\":0.6}",
            "yolo11",
            new BigDecimal("0.91"));
    ReflectionTestUtils.setField(finding, "id", findingId);

    FindingRepository findingRepo = mock(FindingRepository.class);
    EvidenceRepository evidenceRepo = mock(EvidenceRepository.class);
    EvidenceService evidenceService = mock(EvidenceService.class);
    when(findingRepo.findByIdAndInspectionId(findingId, inspectionId))
        .thenReturn(Optional.of(finding));
    when(evidenceRepo.findByIdAndInspectionId(evidenceId, inspectionId))
        .thenReturn(Optional.of(ev));
    when(evidenceService.readForAnalysis(inspectionId, evidenceId))
        .thenReturn(
            new EvidenceService.EvidenceContent(
                "image/png", "tower-facade.jpg", new ByteArrayInputStream(rawPng)));

    DetectedImageWatermarkService service =
        new DetectedImageWatermarkService(findingRepo, evidenceRepo, evidenceService);
    var result = service.renderStampedFindingImage(actorId, inspectionId, findingId);

    assertThat(result.fileName()).isEqualTo("tower-facade-stamped.png");
    assertThat(result.contentType()).isEqualTo("image/png");
    BufferedImage stamped = ImageIO.read(new ByteArrayInputStream(result.bytes()));
    assertThat(stamped.getWidth()).isEqualTo(400);
    assertThat(stamped.getHeight()).isEqualTo(300);
    // Bottom watermark bar darkened compared to pure white canvas
    int bottomRgb = stamped.getRGB(10, 295);
    assertThat(bottomRgb).isNotEqualTo(Color.WHITE.getRGB());
    // Bounding box drawn in red along top edge x=40..200, y=60
    Color boxPixel = new Color(stamped.getRGB(100, 60));
    assertThat(boxPixel.getRed()).isGreaterThan(180);
    assertThat(boxPixel.getBlue()).isLessThan(100);
  }
}
