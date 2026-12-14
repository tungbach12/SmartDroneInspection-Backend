package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.shared.api.FlightPermitVisionPort;
import com.smartdroneinspection.shared.api.FlightPermitVisionPort.ExtractedPermit;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class FlightPermitExtractionServiceTest {

  private static final UUID INSPECTOR_ID = UUID.randomUUID();
  private static final UUID INSPECTION_ID = UUID.randomUUID();

  @Test
  void parsesVietnameseDecree288PermitTextWithSpacingArtifactsCleanly() {
    String raw =
        """
        BỘ TỔNG THAM MƯU
        CỤC TÁC CHIẾN
        Số: 184/TC -QC
        Căn cứ Nghị định số 288/2025/NĐ - CP ngày 05 tháng 11 năm 2025 của Chính phủ;
        Cục Tác chiến –   Bộ Tổng Tham mưu có ý kiến như sau:
        c) Thời gian bay: 30 ngày, từ 00:00 ngày 15/12/2026 đến 23:59 ngày 14/01/2027 (khung giờ tác nghiệp chính: 08:00 – 10:00 ngày 16/12/2026).
        """;

    ExtractedPermit parsed = FlightPermitExtractionService.parseTextPermit(raw);
    assertThat(parsed.permitNumber()).isEqualTo("184/TC-QC");
    assertThat(parsed.issuingAuthority()).isEqualTo("Cục Tác chiến - Bộ Tổng Tham mưu");
    assertThat(parsed.validFrom()).isEqualTo("2026-12-15T00:00");
    assertThat(parsed.validTo()).isEqualTo("2027-01-14T23:59");
  }

  @Test
  void shortCircuitsDigitalPdfWithoutInvokingVisionPortWhenAllFieldsExtracted() throws Exception {
    FlightPermitVisionPort vision = mock(FlightPermitVisionPort.class);
    FlightPermitExtractionService service =
        new FlightPermitExtractionService(
            activeInspector(), assignedInspection(), Optional.of(vision));

    byte[] pdfBytes =
        buildPdf(
            "Permit No: 245/GP-TC-2026",
            "Issuing Authority: Cuc Tac chien - Bo Tong Tham muu",
            "Validity Window: 2026-12-15 00:00 to 2027-01-14 23:59");
    MockMultipartFile file =
        new MockMultipartFile("file", "permit.pdf", "application/pdf", pdfBytes);

    var response = service.extract(INSPECTOR_ID, INSPECTION_ID, file, null);

    assertThat(response.permitNumber()).isEqualTo("245/GP-TC-2026");
    assertThat(response.issuingAuthority()).isEqualTo("Cuc Tac chien - Bo Tong Tham muu");
    assertThat(response.validFrom()).isEqualTo("2026-12-15T00:00");
    assertThat(response.validTo()).isEqualTo("2027-01-14T23:59");
    assertThat(response.source()).isEqualTo("PDF_TEXT");
    verify(vision, never()).extract(any(), anyString(), anyString());
  }

  @Test
  void usesVisionPortForImagesAndDegradesGracefullyWhenVisionFails() throws Exception {
    FlightPermitVisionPort vision = mock(FlightPermitVisionPort.class);
    when(vision.extract(any(), anyString(), anyString()))
        .thenReturn(
            new ExtractedPermit(
                "245/GP-TC-2026",
                "Cục Tác chiến – Bộ Tổng Tham mưu",
                "2026-12-15T00:00",
                "2027-01-14T23:59"));

    FlightPermitExtractionService service =
        new FlightPermitExtractionService(
            activeInspector(), assignedInspection(), Optional.of(vision));

    MockMultipartFile photo =
        new MockMultipartFile("file", "permit.png", "image/png", buildPngImage());
    var visionResponse = service.extract(INSPECTOR_ID, INSPECTION_ID, photo, null);

    assertThat(visionResponse.permitNumber()).isEqualTo("245/GP-TC-2026");
    assertThat(visionResponse.issuingAuthority()).isEqualTo("Cục Tác chiến - Bộ Tổng Tham mưu");
    assertThat(visionResponse.validFrom()).isEqualTo("2026-12-15T00:00");
    assertThat(visionResponse.validTo()).isEqualTo("2027-01-14T23:59");
    assertThat(visionResponse.source()).isEqualTo("VISION_AI");

    // Complete OCR text short-circuits without calling Vision AI at all
    var completeOcr =
        service.extract(
            INSPECTOR_ID,
            INSPECTION_ID,
            photo,
            "Số: 184/TC-QC\nCục Tác chiến – Bộ Tổng Tham mưu\nThời gian bay: từ ngày 15/12/2026 đến ngày 14/01/2027");
    assertThat(completeOcr.permitNumber()).isEqualTo("184/TC-QC");
    assertThat(completeOcr.validFrom()).isEqualTo("2026-12-15T00:00");
    assertThat(completeOcr.validTo()).isEqualTo("2027-01-14T23:59");
    assertThat(completeOcr.source()).isEqualTo("OCR_TEXT");
    verify(vision, org.mockito.Mockito.times(1)).extract(any(), anyString(), any());

    // Partial OCR still invokes Vision AI and degrades cleanly if Vision fails
    when(vision.extract(any(), anyString(), any())).thenThrow(new IOException("provider offline"));
    var fallback = service.extract(INSPECTOR_ID, INSPECTION_ID, photo, "Số: 184/TC-QC");
    assertThat(fallback.permitNumber()).isEqualTo("184/TC-QC");
    assertThat(fallback.source()).isEqualTo("OCR_TEXT");
    assertThat(fallback.notices()).anyMatch(n -> n.contains("Vision AI unavailable"));
  }

  @Test
  void rejectsUnassignedOrNonInspectorCaller() throws IOException {
    UserAccess nonInspector = mock(UserAccess.class);
    when(nonInspector.findActiveUser(INSPECTOR_ID))
        .thenReturn(Optional.of(new ActiveUser(INSPECTOR_ID, Set.of("MANAGER"), "Mgr")));
    FlightPermitExtractionService service =
        new FlightPermitExtractionService(
            nonInspector, mock(InspectionRepository.class), Optional.empty());

    MockMultipartFile photo =
        new MockMultipartFile("file", "permit.png", "image/png", buildPngImage());
    assertThatThrownBy(() -> service.extract(INSPECTOR_ID, INSPECTION_ID, photo, null))
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.code()).isEqualTo("FORBIDDEN"));
  }

  private static UserAccess activeInspector() {
    UserAccess users = mock(UserAccess.class);
    when(users.findActiveUser(INSPECTOR_ID))
        .thenReturn(Optional.of(new ActiveUser(INSPECTOR_ID, Set.of("INSPECTOR"), "Inspector")));
    return users;
  }

  private static InspectionRepository assignedInspection() {
    InspectionRepository repo = mock(InspectionRepository.class);
    when(repo.findAssignedByInspector(INSPECTION_ID, INSPECTOR_ID))
        .thenReturn(Optional.of(mock(Inspection.class)));
    return repo;
  }

  private static byte[] buildPdf(String... lines) throws IOException {
    try (PDDocument doc = new PDDocument();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PDPage page = new PDPage();
      doc.addPage(page);
      try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
        stream.beginText();
        stream.setFont(PDType1Font.HELVETICA, 12);
        stream.newLineAtOffset(50, 720);
        for (String line : lines) {
          stream.showText(line);
          stream.newLineAtOffset(0, -18);
        }
        stream.endText();
      }
      doc.save(out);
      return out.toByteArray();
    }
  }

  private static byte[] buildPngImage() throws IOException {
    BufferedImage img = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = img.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 40, 40);
    g.dispose();
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      ImageIO.write(img, "png", out);
      return out.toByteArray();
    }
  }
}
