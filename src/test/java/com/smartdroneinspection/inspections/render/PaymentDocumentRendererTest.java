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

    assertThat(html).contains("Thông báo thanh toán");
    assertThat(html).contains("SDI-PAY-ABCD1234");
    assertThat(html).contains("25/11/2026");
    assertThat(html).contains("Số tiền cần thanh toán", "693.000 đ");
    assertThat(html)
        .contains("không thay thế hóa đơn giá trị gia tăng")
        .doesNotContain("VAT rate", "VAT amount");
    assertThat(html).doesNotContain("Mã giao dịch");
  }

  @Test
  void overdueNoticeSaysTheDeadlinePassed() {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    String html =
        renderer.toHtml(
            details(PaymentDocumentRenderer.Kind.NOTICE, "PAYMENT_DUE", null, DUE, true));

    assertThat(html).contains("Đã quá hạn thanh toán");
  }

  @Test
  void receiptPrintsBothDepositAndFinalPaymentTransactions() {
    PaymentDocumentRenderer renderer = new PaymentDocumentRenderer();

    String html =
        renderer.toHtml(
            details(PaymentDocumentRenderer.Kind.RECEIPT, "PAID", "SEPAY #998877", DUE, false));

    assertThat(html)
        .contains("Biên lai thanh toán", "Tổng đã thanh toán (2 lần)", "Lịch sử giao dịch");
    assertThat(html)
        .contains("SEPAY #112233", "297.000 đ", "10/11/2026 09:00")
        .contains("SEPAY #998877", "693.000 đ", "12/11/2026 09:00")
        .contains("990.000 đ");
    assertThat(html).doesNotContain("VAT rate", "VAT amount", "Hạn thanh toán");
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
                null));

    assertThat(html).contains("Thông tin thanh toán", "VNPAY #998877", "990.000 đ");
    assertThat(html).doesNotContain("Tổng đã thanh toán (2 lần)", "Lịch sử giao dịch");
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
              "Tổng đã thanh toán",
              "990.000 đ",
              "Đặt cọc",
              "297.000 đ",
              "Còn lại",
              "693.000 đ")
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
        kind == PaymentDocumentRenderer.Kind.RECEIPT ? "SEPAY #112233" : null);
  }
}
