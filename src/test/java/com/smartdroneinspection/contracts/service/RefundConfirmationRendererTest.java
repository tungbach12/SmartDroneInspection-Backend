package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class RefundConfirmationRendererTest {
  @Test
  void printsTheCompletedTransferAndBreakdown() throws Exception {
    var receipt =
        new RefundConfirmationRenderer(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "Nguyễn An",
            "Cầu A & B",
            BigDecimal.valueOf(11000000),
            BigDecimal.valueOf(3300000),
            BigDecimal.valueOf(7700000),
            Instant.parse("2026-12-23T15:46:22Z"),
            "REF-123");
    try (var doc = PDDocument.load(receipt.render())) {
      assertThat(doc.getNumberOfPages()).isEqualTo(1);
      assertThat(new PDFTextStripper().getText(doc))
          .contains(
              "Xác nhận hoàn tiền",
              "Nguyễn An",
              "Cầu A & B",
              "11.000.000 đ",
              "3.300.000 đ",
              "7.700.000 đ",
              "22:46:22",
              "REF-123");
    }
  }
}
