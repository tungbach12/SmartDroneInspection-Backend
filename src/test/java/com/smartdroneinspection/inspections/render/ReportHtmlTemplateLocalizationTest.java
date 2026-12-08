package com.smartdroneinspection.inspections.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.inspections.spi.ReportRenderPort;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class ReportHtmlTemplateLocalizationTest {

  @Test
  void localizesSystemLabelsButPreservesAuthoredReportText() {
    String authoredSummary = "Inspector-authored North span assessment";
    var context =
        new ReportRenderPort.RenderContext(
            "SDI-RPT-TEST-V1",
            1,
            "SUBMITTED",
            "Inspect the bridge",
            "Bridge 01",
            "Organization",
            "Inspector",
            null,
            null,
            new ReportRenderPort.ReportContext(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "permit.pdf",
                List.of("Mố cầu M1"),
                List.of("Phiên 1 · Ghi chú danh sách kiểm tra trước chuyến bay: Normal wear"),
                null),
            null,
            null,
            null,
            new ReportRenderPort.Sections(authoredSummary, null, null, null, null, null, null),
            List.of(),
            List.of(),
            Locale.forLanguageTag("vi"));

    String html = ReportHtmlTemplate.render(context, true);

    assertThat(html)
        .contains("Báo cáo kiểm tra công trình hạ tầng")
        .contains("1. Thông tin nhận dạng")
        .contains("3. Phương pháp, thiết bị và điều kiện")
        .contains("Ghi chú danh sách kiểm tra trước chuyến bay")
        .contains("Normal wear")
        .doesNotContain("Infrastructure Asset Inspection Report")
        .doesNotContain("Executive summary")
        .doesNotContain("Pre-flight checklist note:");
  }

  @Test
  void rendersThreeTierEvidenceWithVideoSourceLinkAndSummaryOnlyClearCaptures() {
    byte[] defectJpg = new byte[] {1, 1, 1}; // Base64 AQEB
    byte[] clearJpg = new byte[] {9, 9, 9}; // Base64 CQkJ

    var context =
        new ReportRenderPort.RenderContext(
            "SDI-RPT-TIER-V1",
            1,
            "SUBMITTED",
            "Inspect commercial tower facade",
            "Tower 01",
            "Organization",
            "Inspector",
            null,
            null,
            null,
            null,
            null,
            null,
            new ReportRenderPort.Sections("Summary", null, null, null, null, null, null),
            List.of(
                new ReportRenderPort.FindingView(
                    "F-1",
                    "ev-defect",
                    "orbit_frame_08s.jpg",
                    "abscission",
                    "HIGH",
                    "Spalling detected from orbital frame · Patch concrete",
                    "CONFIRMED",
                    "2026-10-08T09:00:00Z",
                    true)),
            List.of(
                new ReportRenderPort.EvidenceView(
                    "ev-defect",
                    "orbit_frame_08s.jpg",
                    "image/jpeg",
                    "2026-10-08T08:15:08Z",
                    "East facade",
                    "session-1",
                    defectJpg,
                    "tower_orbit.mp4",
                    8.0),
                new ReportRenderPort.EvidenceView(
                    "ev-video",
                    "tower_orbit.mp4",
                    "video/mp4",
                    "2026-10-08T08:15:00Z",
                    "Full perimeter",
                    "session-1",
                    null,
                    null,
                    null),
                new ReportRenderPort.EvidenceView(
                    "ev-clear",
                    "clear_north_facade.jpg",
                    "image/jpeg",
                    "2026-10-08T08:17:00Z",
                    "North facade",
                    "session-1",
                    clearJpg,
                    null,
                    null)),
            Locale.ENGLISH);

    String html = ReportHtmlTemplate.render(context, false);

    assertThat(html)
        .contains("Defect Evidence")
        .contains("Flight Video")
        .contains("Clear / Reference Capture")
        .contains("Source video: tower_orbit.mp4 @ 00:08")
        .contains("Flight video captures")
        .contains("Clear / reference captures summary")
        .contains(
            "1 clean captures recorded with zero defects (full plates omitted from PDF for clarity).")
        .contains("clear_north_facade.jpg")
        .contains("data:image/jpeg;base64,AQEB")
        .doesNotContain("CQkJ");
  }

  @Test
  void groupsAndSortsEvidenceFindingsAndAppendicesByInspectionCategory() {
    byte[] img = new byte[] {1, 2, 3};
    var context =
        new ReportRenderPort.RenderContext(
            "SDI-RPT-CAT-V1",
            1,
            "SUBMITTED",
            "Inspect tower",
            "Skyline Tower",
            "Organization",
            "Inspector",
            null,
            null,
            new ReportRenderPort.ReportContext(
                "Org",
                "BLD-1",
                "Skyline Tower",
                "HCMC",
                "High-rise",
                null,
                null,
                null,
                "permit.pdf",
                List.of("Roof Deck", "Curtain Wall"),
                List.of(),
                null),
            null,
            null,
            null,
            new ReportRenderPort.Sections("Summary", null, null, null, null, null, null),
            List.of(
                new ReportRenderPort.FindingView(
                    "F-uncat",
                    "ev-uncat",
                    "uncat.jpg",
                    "Unlinked Crack",
                    "LOW",
                    "Notes",
                    "CONFIRMED",
                    "2026-10-08T09:00:00Z",
                    true,
                    null),
                new ReportRenderPort.FindingView(
                    "F-curtain",
                    "ev-curtain",
                    "curtain.jpg",
                    "Glass Chip",
                    "MEDIUM",
                    "Notes",
                    "CONFIRMED",
                    "2026-10-08T09:01:00Z",
                    true,
                    "Curtain Wall"),
                new ReportRenderPort.FindingView(
                    "F-roof",
                    "ev-roof",
                    "roof.jpg",
                    "Membrane Tear",
                    "HIGH",
                    "Notes",
                    "CONFIRMED",
                    "2026-10-08T09:02:00Z",
                    true,
                    "Roof Deck")),
            List.of(
                new ReportRenderPort.EvidenceView(
                    "ev-uncat",
                    "uncat.jpg",
                    "image/jpeg",
                    "2026-10-08T08:00:00Z",
                    "Courtyard",
                    "s1",
                    img,
                    null,
                    null,
                    null,
                    null,
                    null),
                new ReportRenderPort.EvidenceView(
                    "ev-curtain",
                    "curtain.jpg",
                    "image/jpeg",
                    "2026-10-08T08:05:00Z",
                    "East facade",
                    "s1",
                    img,
                    null,
                    null,
                    null,
                    null,
                    "Curtain Wall"),
                new ReportRenderPort.EvidenceView(
                    "ev-roof",
                    "roof.jpg",
                    "image/jpeg",
                    "2026-10-08T08:10:00Z",
                    "Top slab",
                    "s1",
                    img,
                    null,
                    null,
                    null,
                    null,
                    "Roof Deck")),
            Locale.forLanguageTag("vi"));

    String html = ReportHtmlTemplate.render(context, false);

    assertThat(html)
        .contains("Roof Deck (1)")
        .contains("Curtain Wall (1)")
        .contains("Chưa phân loại / Chung (1)");
    int roofFindingPos = html.indexOf("Membrane Tear");
    int curtainFindingPos = html.indexOf("Glass Chip");
    int uncatFindingPos = html.indexOf("Unlinked Crack");
    assertThat(roofFindingPos).isLessThan(curtainFindingPos);
    assertThat(curtainFindingPos).isLessThan(uncatFindingPos);
  }
}
