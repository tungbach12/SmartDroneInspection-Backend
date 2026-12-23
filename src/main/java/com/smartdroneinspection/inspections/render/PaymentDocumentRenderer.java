package com.smartdroneinspection.inspections.render;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Renders internal payment documents from stored payment state, not tax invoices. */
@Component
public class PaymentDocumentRenderer {

  private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

  public enum Kind {
    NOTICE,
    RECEIPT
  }

  public record Details(
      Kind kind,
      String documentRef,
      String reportReference,
      String assetLabel,
      String organizationLabel,
      BigDecimal totalAmount,
      BigDecimal paidDeposit,
      BigDecimal balanceAmount,
      String paymentStatus,
      String paymentMethod,
      String paymentReference,
      Instant paidAt,
      Instant dueAt,
      boolean overdue,
      Instant depositPaidAt,
      String depositPaymentMethod,
      String depositPaymentReference,
      BigDecimal refunded,
      java.util.UUID orderId) {
    public Details(
        Kind kind,
        String documentRef,
        String reportReference,
        String assetLabel,
        String organizationLabel,
        BigDecimal totalAmount,
        BigDecimal paidDeposit,
        BigDecimal balanceAmount,
        String paymentStatus,
        String paymentMethod,
        String paymentReference,
        Instant paidAt,
        Instant dueAt,
        boolean overdue,
        Instant depositPaidAt,
        String depositPaymentMethod,
        String depositPaymentReference) {
      this(
          kind,
          documentRef,
          reportReference,
          assetLabel,
          organizationLabel,
          totalAmount,
          paidDeposit,
          balanceAmount,
          paymentStatus,
          paymentMethod,
          paymentReference,
          paidAt,
          dueAt,
          overdue,
          depositPaidAt,
          depositPaymentMethod,
          depositPaymentReference,
          BigDecimal.ZERO,
          null);
    }
  }

  public byte[] render(Details details) throws IOException {
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PdfRendererBuilder builder = new PdfRendererBuilder();
      builder.useFastMode();
      registerFont(builder, "Regular", 400);
      registerFont(builder, "Bold", 700);
      builder.withHtmlContent(toHtml(details), null);
      builder.toStream(out);
      builder.run();
      return out.toByteArray();
    }
  }

  private static void registerFont(PdfRendererBuilder builder, String style, int weight) {
    builder.useFont(
        () ->
            PaymentDocumentRenderer.class.getResourceAsStream(
                "/fonts/payment-document/SdiReceiptSans-" + style + ".ttf"),
        "Receipt Sans",
        weight,
        PdfRendererBuilder.FontStyle.NORMAL,
        true);
  }

  String toHtml(Details details) {
    boolean receipt = details.kind() == Kind.RECEIPT;
    boolean hasTwoPayments = receipt && details.paidDeposit() != null;
    String title = receipt ? "Biên lai thanh toán" : "Thông báo thanh toán";
    String amountLabel =
        hasTwoPayments
            ? "Tổng đã thanh toán (2 lần)"
            : receipt ? "Tổng đã thanh toán" : "Số tiền cần thanh toán";
    BigDecimal amount =
        receipt || details.paidDeposit() == null ? details.totalAmount() : details.balanceAmount();
    StringBuilder body = new StringBuilder();
    body.append("<div class=\"brand\">SmartDroneInspection</div><h1>")
        .append(title)
        .append("</h1><div class=\"sub\">")
        .append(escape(details.documentRef()))
        .append(
            details.orderId() == null
                ? ""
                : " · Mã đơn "
                    + details.orderId().toString().substring(0, 8).toUpperCase(Locale.ROOT))
        .append("</div><table class=\"summary\"><tr><td>")
        .append(amountLabel)
        .append("</td><td class=\"summary-amount\">")
        .append(money(amount))
        .append("</td></tr></table>");

    body.append("<h2>Thông tin kiểm định</h2><table class=\"meta\">");
    if (details.reportReference() != null) row(body, "Mã báo cáo", details.reportReference());
    row(body, "Công trình", details.assetLabel());
    row(body, "Khách hàng", details.organizationLabel());
    body.append("</table>");
    if (!receipt && details.paidDeposit() != null) {
      body.append("<h2>Chi tiết số tiền</h2><table class=\"meta\">");
      row(body, "Giá trị đợt bay", money(details.totalAmount()));
      row(body, "Tiền đặt cọc đã thanh toán", money(details.paidDeposit()));
      body.append("</table>");
    }
    if (receipt
        && details.refunded() != null
        && details.refunded().signum() > 0
        && details.totalAmount() != null) {
      body.append("<h2>Hoàn tiền</h2><table class=\"meta\">");
      row(body, "Số tiền đã hoàn", money(details.refunded()));
      row(
          body,
          "Thực trả sau hoàn tiền",
          money(details.totalAmount().subtract(details.refunded())));
      body.append("</table>");
    }

    if (hasTwoPayments) {
      body.append("<h2>Lịch sử giao dịch</h2><table class=\"tx\">")
          .append(
              "<thead><tr><th class=\"tx-stage\">Khoản thu</th><th class=\"tx-date\">Thời gian"
                  + " (GMT+7)</th><th class=\"tx-method\">Phương thức</th><th class=\"tx-ref\">Mã tham"
                  + " chiếu</th><th class=\"tx-amt\">Số tiền</th></tr></thead><tbody>");
      txRow(
          body,
          "Đặt cọc",
          format(details.depositPaidAt()),
          methodLabel(details.depositPaymentMethod()),
          details.depositPaymentReference(),
          money(details.paidDeposit()));
      txRow(
          body,
          "Còn lại",
          format(details.paidAt()),
          methodLabel(details.paymentMethod()),
          details.paymentReference(),
          money(details.balanceAmount()));
      body.append("</tbody></table>");
    } else {
      body.append("<h2>Thông tin thanh toán</h2><table class=\"meta\">");
      row(
          body,
          "Trạng thái thanh toán",
          receipt ? "Đã thanh toán" : details.overdue() ? "Quá hạn" : "Chờ thanh toán");
      if (receipt) {
        row(body, "Thanh toán lúc", format(details.paidAt()));
        row(body, "Phương thức", methodLabel(details.paymentMethod()));
        row(body, "Mã giao dịch", details.paymentReference());
      } else {
        if (details.dueAt() != null) {
          row(body, "Hạn thanh toán", format(details.dueAt()));
        }
        if (details.overdue()) {
          row(
              body,
              "Lưu ý",
              "Đã quá hạn thanh toán. Vui lòng thanh toán số tiền còn lại hoặc liên hệ người phụ trách dịch vụ.");
        }
      }
      body.append("</table>");
    }
    body.append("<p class=\"note\">Xuất lúc ")
        .append(format(Instant.now()))
        .append(" (GMT+7) · Chứng từ này không thay thế hóa đơn giá trị gia tăng.</p>");

    return """
        <!DOCTYPE html>
        <html lang="vi"><head><meta charset="utf-8"/><title>%s</title>
        <style>
          @page { size: A4; margin: 15mm 16mm; }
          body { font-family: 'Receipt Sans', sans-serif; font-size: 10.5pt; color: #182431; }
          .brand { color: #365b79; font-size: 11pt; font-weight: bold; }
          h1 { font-size: 20pt; margin: 1.5mm 0 2mm; color: #12324f; }
          h2 { font-size: 12pt; margin: 6mm 0 1.5mm; color: #12324f; page-break-after: avoid; }
          table { width: 100%%; border-collapse: collapse; table-layout: fixed; }
          .summary { background: #eaf1f7; color: #12324f; font-weight: bold; }
          .summary td { padding: 4mm; }
          .summary-amount { font-size: 14.5pt; text-align: right; }
          .meta td { border-bottom: 0.5pt solid #d5dfe7; padding: 1.6mm 1mm; vertical-align: top; }
          .meta tr { page-break-inside: avoid; }
          td.label { width: 36%%; color: #465769; }
          td.value { font-weight: bold; word-wrap: break-word; }
          .tx { font-size: 9pt; }
          .tx th { text-align: left; color: #465769; border-bottom: 1pt solid #9db2c3; padding: 1.6mm 1mm; }
          .tx td { border-bottom: 0.5pt solid #d5dfe7; padding: 1.6mm 1mm; vertical-align: top; word-wrap: break-word; }
          .tx tr { page-break-inside: avoid; }
          .tx-stage { width: 18%%; }
          .tx-date { width: 19%%; }
          .tx-method { width: 18%%; }
          .tx-ref { width: 24%%; }
          .tx-amt { width: 21%%; text-align: right; font-weight: bold; white-space: nowrap; }
          .tx th.tx-amt { text-align: right; }
          .sub { margin: 0 0 4.5mm; font-size: 9.2pt; color: #465769; }
          .note { border-top: 0.5pt solid #d5dfe7; padding-top: 3mm; color: #465769; font-size: 9pt; margin: 6mm 0 0; }
        </style></head><body>%s</body></html>
        """
        .formatted(title, body);
  }

  private static void txRow(
      StringBuilder body,
      String payment,
      String paidAt,
      String method,
      String reference,
      String amount) {
    body.append("<tr><td>")
        .append(escape(payment))
        .append("</td><td>")
        .append(escape(paidAt))
        .append("</td><td>")
        .append(escape(method == null || method.isBlank() ? "Chưa ghi nhận" : method))
        .append("</td><td>")
        .append(escape(reference == null || reference.isBlank() ? "—" : reference))
        .append("</td><td class=\"tx-amt\">")
        .append(escape(amount))
        .append("</td></tr>");
  }

  private static String methodLabel(String method) {
    if (method == null || method.isBlank()) {
      return null;
    }
    String normalized = method.trim().toUpperCase(Locale.ROOT);
    if ("SEPAY".equals(normalized)) {
      return "Sepay (VietQR)";
    }
    if ("VNPAY".equals(normalized)) {
      return "VNPay";
    }
    if ("MANUAL_WIRE".equals(normalized)) {
      return "Chuyển khoản ngân hàng";
    }
    return method.trim();
  }

  private static void row(StringBuilder body, String label, String value) {
    body.append("<tr><td class=\"label\">")
        .append(escape(label))
        .append("</td><td class=\"value\">")
        .append(escape(value == null || value.isBlank() ? "Chưa ghi nhận" : value))
        .append("</td></tr>");
  }

  private static String money(BigDecimal amount) {
    if (amount == null) {
      return "Chưa ghi nhận";
    }
    NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
    format.setMaximumFractionDigits(0);
    return format.format(amount.setScale(0, RoundingMode.HALF_UP)) + " đ";
  }

  private static String format(Instant instant) {
    return instant == null ? "Chưa ghi nhận" : DATE.format(instant.atZone(VN_ZONE));
  }

  static String escape(String value) {
    if (value == null) {
      return "";
    }
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
