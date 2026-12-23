package com.smartdroneinspection.inspections.render;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentDocumentRendererTest {

  private static final Instant DUE = Instant.parse("2026-11-25T03:00:00Z");

  @Test
  void noticePrintsTheDueDateAndDisclaimsTaxInvoiceStatus() {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    String html =
        renderer.toHtml(
            details(PaymentDocumentRenderer.Kind.NOTICE, "PAYMENT_DUE", null, DUE, false));

    assertThat(html).contains("Payment notice");
    assertThat(html).contains("SDI-PAY-ABCD1234");
    assertThat(html).contains("25/11/2026");
    assertThat(html).contains("Amount due", "Remaining balance", "693.000 VND");
    assertThat(html).contains("not a tax invoice").doesNotContain("VAT rate", "VAT amount");
    assertThat(html).doesNotContain("Transaction reference");
  }

  @Test
  void overdueNoticeSaysTheDeadlinePassed() {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    String html =
        renderer.toHtml(
            details(PaymentDocumentRenderer.Kind.NOTICE, "PAYMENT_DUE", null, DUE, true));

    assertThat(html).contains("The payment deadline has passed");
  }

  @Test
  void receiptPrintsBothDepositAndFinalPaymentTransactions() {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    String html =
        renderer.toHtml(
            details(PaymentDocumentRenderer.Kind.RECEIPT, "PAID", "SEPAY #998877", DUE, false));

    assertThat(html).contains("Payment receipt", "Total paid (2 payments)", "Payment transactions");
    assertThat(html)
        .contains("SEPAY #112233", "297.000 VND", "10/11/2026 09:00")
        .contains("SEPAY #998877", "693.000 VND", "12/11/2026 09:00")
        .contains("990.000 VND");
    assertThat(html).doesNotContain("VAT rate", "VAT amount", "Payment due by");
  }

  @Test
  void singlePaymentReceiptOmitsDepositRow() {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    String html =
        renderer.toHtml(
            new PaymentDocumentRenderer.Details(
                PaymentDocumentRenderer.Kind.RECEIPT,
                "SDI-PAY-ABCD1234",
                "SDI-RPT-EFGH5678-V1",
                "AST-001 · Tower",
                "Acme Inspection Client",
                new BigDecimal("990000"),
                null,
                null,
                "PAID",
                "VNPAY",
                "VNPAY #998877",
                Instant.parse("2026-11-12T02:00:00Z"),
                DUE,
                false,
                null,
                null,
                null,
                null));

    assertThat(html).contains("Settlement details", "VNPAY #998877", "990.000 VND");
    assertThat(html).doesNotContain("Total paid (2 payments)", "Payment transactions");
  }

  @Test
  void rendersSelectablePdfBytes() throws Exception {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    byte[] pdf =
        renderer.render(
            details(PaymentDocumentRenderer.Kind.RECEIPT, "PAID", "SEPAY #1", DUE, false));

    try (var document = org.apache.pdfbox.pdmodel.PDDocument.load(pdf)) {
      assertThat(document.getNumberOfPages()).isEqualTo(1);
      String text = new org.apache.pdfbox.text.PDFTextStripper().getText(document);
      assertThat(text)
          .contains(
              "Tòa tháp văn phòng Sunrise Tower",
              "Total paid",
              "990.000 VND",
              "Deposit paid",
              "297.000 VND",
              "Final payment",
              "693.000 VND")
          .doesNotContain("VAT rate", "VAT amount");
    }
  }

  @Test
  void amountsAndLabelsAreEscaped() {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    String html =
        renderer.toHtml(
            new PaymentDocumentRenderer.Details(
                PaymentDocumentRenderer.Kind.NOTICE,
                "SDI-PAY-ABCD1234",
                null,
                "Asset <script>",
                "Org & Co",
                new BigDecimal("1000000"),
                null,
                null,
                "PAYMENT_DUE",
                null,
                null,
                null,
                DUE,
                false,
                null,
                null,
                null,
                null));

    assertThat(html).contains("Asset &lt;script&gt;");
    assertThat(html).contains("Org &amp; Co");
    assertThat(html).doesNotContain("<script>");
  }

  private static PaymentDocumentRenderer.Details details(
      PaymentDocumentRenderer.Kind kind,
      String status,
      String reference,
      Instant dueAt,
      boolean overdue) {
    return details(kind, status, reference, dueAt, overdue, null);
  }

  @Test
  void vietnameseRefundKeepsBothOriginalPaymentsAndShowsNetOnOnePage() throws Exception {
    var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
    try {
      org.springframework.context.i18n.LocaleContextHolder.setLocale(
          java.util.Locale.forLanguageTag("vi-VN"));
      var info =
          new com.smartdroneinspection.shared.api.InspectionReportAcceptancePort
              .PaymentDocumentInfo("PAY-7", new BigDecimal("990000"), "RETURN-7");
      byte[] pdf =
          new PaymentDocumentRenderer()
              .render(
                  details(PaymentDocumentRenderer.Kind.RECEIPT, "PAID", "PAY-7", DUE, false, info));
      try (var doc = org.apache.pdfbox.pdmodel.PDDocument.load(pdf)) {
        assertThat(doc.getNumberOfPages()).isEqualTo(1);
        assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(doc))
            .contains(
                "Biên lai thanh toán",
                "Đã hoàn tiền toàn bộ",
                "297.000 VND",
                "693.000 VND",
                "PAY-7",
                "RETURN-7",
                "Thực trả sau hoàn 0 VND")
            .doesNotContain("PAID");
      }
    } finally {
      org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous);
    }
  }

  private static PaymentDocumentRenderer.Details details(
      PaymentDocumentRenderer.Kind kind,
      String status,
      String reference,
      Instant dueAt,
      boolean overdue,
      com.smartdroneinspection.shared.api.InspectionReportAcceptancePort.PaymentDocumentInfo info) {
    return new PaymentDocumentRenderer.Details(
        kind,
        "SDI-PAY-ABCD1234",
        "SDI-RPT-EFGH5678-V1",
        "AST-001 · Tòa tháp văn phòng Sunrise Tower",
        "Acme Inspection Client",
        new BigDecimal("990000"),
        new BigDecimal("297000"),
        new BigDecimal("693000"),
        status,
        "SEPAY",
        reference,
        kind == PaymentDocumentRenderer.Kind.RECEIPT ? Instant.parse("2026-11-12T02:00:00Z") : null,
        dueAt,
        overdue,
        kind == PaymentDocumentRenderer.Kind.RECEIPT ? Instant.parse("2026-11-10T02:00:00Z") : null,
        kind == PaymentDocumentRenderer.Kind.RECEIPT ? "SEPAY" : null,
        kind == PaymentDocumentRenderer.Kind.RECEIPT ? "SEPAY #112233" : null,
        info);
  }
}
