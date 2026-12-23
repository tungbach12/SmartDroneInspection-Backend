package com.smartdroneinspection.inspections.render;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.smartdroneinspection.shared.api.InspectionReportAcceptancePort.PaymentDocumentInfo;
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
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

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
      PaymentDocumentInfo info) {}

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
    var info = details.info();
    boolean refunded =
        receipt
            && info != null
            && info.refundedAmount() != null
            && info.refundedAmount().signum() > 0;
    String status =
        switch (details.paymentStatus() == null ? "" : details.paymentStatus()) {
          case "PAID" -> label("PAID", "Đã thanh toán");
          case "PAYMENT_DUE" -> label("PAYMENT_DUE", "Chờ thanh toán");
          default -> details.paymentStatus();
        };
    if (refunded && details.totalAmount() != null) {
      status =
          info.refundedAmount().compareTo(details.totalAmount()) == 0
              ? label("Fully refunded", "Đã hoàn tiền toàn bộ")
              : label("Partially refunded", "Đã hoàn một phần");
    }
    String title =
        receipt
            ? label("Payment receipt", "Biên lai thanh toán")
            : label("Payment notice", "Thông báo thanh toán");
    String amountLabel =
        hasTwoPayments
            ? label("Total paid (2 payments)", "Tổng đã trả (2 lần)")
            : receipt ? label("Total paid", "Tổng đã trả") : label("Amount due", "Số tiền cần trả");
    BigDecimal amount =
        receipt || details.paidDeposit() == null ? details.totalAmount() : details.balanceAmount();
    StringBuilder body = new StringBuilder();
    body.append("<div class=\"brand\">SmartDroneInspection</div><h1>")
        .append(title)
        .append("</h1><table class=\"summary\"><tr><td>")
        .append(amountLabel)
        .append("</td><td class=\"summary-amount\">")
        .append(money(amount))
        .append("</td></tr></table>");

    body.append("<h2>")
        .append(label("Inspection details", "Thông tin kiểm định"))
        .append("</h2><table class=\"meta\">");
    row(body, label("Document reference", "Mã chứng từ"), details.documentRef());
    row(body, label("Report reference", "Mã báo cáo"), details.reportReference());
    row(body, label("Asset", "Tài sản"), details.assetLabel());
    row(body, label("Billed to", "Khách hàng"), details.organizationLabel());
    if (hasTwoPayments) {
      row(body, label("Payment status", "Trạng thái thanh toán"), status);
    }
    body.append("</table>");

    body.append("<h2>")
        .append(label("Payment breakdown", "Chi tiết thanh toán"))
        .append("</h2><table class=\"meta\">");
    row(body, label("Contract total", "Tổng giá trị"), money(details.totalAmount()));
    if (details.paidDeposit() != null) {
      row(body, label("Deposit paid", "Tiền cọc đã trả"), money(details.paidDeposit()));
      row(
          body,
          receipt
              ? label("Final payment", "Thanh toán còn lại")
              : label("Remaining balance", "Số dư còn lại"),
          money(details.balanceAmount()));
    }
    body.append("</table>");

    if (hasTwoPayments) {
      body.append("<h2>")
          .append(label("Payment transactions", "Giao dịch thanh toán"))
          .append("</h2><table class=\"tx\">")
          .append(
              label(
                  "<thead><tr><th class=\"tx-stage\">Payment</th><th class=\"tx-date\">Paid at"
                      + " (ICT)</th><th class=\"tx-method\">Method</th><th class=\"tx-ref\">Order /"
                      + " Ref</th><th class=\"tx-amt\">Amount</th></tr></thead><tbody>",
                  "<thead><tr><th class=\"tx-stage\">Khoản thu</th><th class=\"tx-date\">Ngày thu (ICT)</th><th class=\"tx-method\">Hình thức</th><th class=\"tx-ref\">Mã giao dịch</th><th class=\"tx-amt\">Số tiền</th></tr></thead><tbody>"));
      txRow(
          body,
          label("Deposit", "Đặt cọc"),
          format(details.depositPaidAt()),
          methodLabel(details.depositPaymentMethod()),
          details.depositPaymentReference(),
          money(details.paidDeposit()));
      txRow(
          body,
          label("Final balance", "Còn lại"),
          format(details.paidAt()),
          methodLabel(details.paymentMethod()),
          details.paymentReference(),
          money(details.balanceAmount()));
      body.append("<tr class=\"tx-total\"><td colspan=\"4\">")
          .append(label("Total paid", "Tổng đã trả"))
          .append("</td><td class=\"tx-amt\">")
          .append(escape(money(details.totalAmount())))
          .append("</td></tr></tbody></table>");
    } else {
      body.append("<h2>")
          .append(label("Settlement details", "Thông tin thanh toán"))
          .append("</h2><table class=\"meta\">");
      row(body, label("Payment status", "Trạng thái thanh toán"), status);
      if (receipt) {
        row(body, label("Paid at (ICT)", "Ngày thu (ICT)"), format(details.paidAt()));
        row(body, label("Method", "Hình thức"), methodLabel(details.paymentMethod()));
        row(body, label("Transaction reference", "Mã giao dịch"), details.paymentReference());
      } else {
        if (details.dueAt() != null) {
          row(body, label("Payment due by (ICT)", "Hạn trả (ICT)"), format(details.dueAt()));
        }
        if (details.overdue()) {
          row(
              body,
              label("Notice", "Lưu ý"),
              label(
                  "The payment deadline has passed. Please settle the outstanding amount or contact your service manager.",
                  "Đã quá hạn thanh toán. Vui lòng thanh toán số tiền còn lại hoặc liên hệ người quản lý."));
        }
      }
      body.append("</table>");
    }
    if (refunded && details.totalAmount() != null) {
      body.append("<h2>")
          .append(label("Refund details", "Thông tin hoàn tiền"))
          .append("</h2><table class=\"meta\">");
      row(body, label("Amount refunded", "Đã hoàn"), money(info.refundedAmount()));
      row(
          body,
          label("Refund transfer reference", "Mã chuyển khoản hoàn"),
          info.refundReferences());
      row(
          body,
          label("Net paid after refunds", "Thực trả sau hoàn"),
          money(details.totalAmount().subtract(info.refundedAmount())));
      body.append("</table>");
    }
    body.append("<p class=\"note\">")
        .append(
            label(
                "This document is not a tax invoice.",
                "Biên lai và thông báo thu không phải là hóa đơn thuế."))
        .append("</p>");

    return """
        <!DOCTYPE html>
        <html lang="%s"><head><meta charset="utf-8"/><title>%s</title>
        <style>
          @page { size: A4; margin: 15mm 18mm; }
          body { font-family: 'Receipt Sans', sans-serif; font-size: 10.5pt; color: #182431; }
          .brand { color: #365b79; font-size: 11pt; font-weight: bold; }
          h1 { font-size: 25pt; margin: 2mm 0 5mm; color: #12324f; }
          h2 { font-size: 12pt; margin: 6mm 0 1.5mm; color: #12324f; page-break-after: avoid; }
          table { width: 100%%; border-collapse: collapse; table-layout: fixed; }
          .summary { background: #eaf1f7; color: #12324f; font-weight: bold; }
          .summary td { padding: 4mm; }
          .summary-amount { font-size: 18pt; text-align: right; }
          .meta td { border-bottom: 0.5pt solid #d5dfe7; padding: 1.65mm 1mm; vertical-align: top; }
          .meta tr { page-break-inside: avoid; }
          td.label { width: 36%%; color: #465769; }
          td.value { font-weight: bold; word-wrap: break-word; }
          .tx { font-size: 9pt; }
          .tx th { text-align: left; color: #465769; border-bottom: 1pt solid #9db2c3; padding: 1.65mm 1mm; }
          .tx td { border-bottom: 0.5pt solid #d5dfe7; padding: 1.65mm 1mm; vertical-align: top; word-wrap: break-word; }
          .tx tr { page-break-inside: avoid; }
          .tx-stage { width: 18%%; }
          .tx-date { width: 20%%; }
          .tx-method { width: 18%%; }
          .tx-ref { width: 25%%; }
          .tx-amt { width: 19%%; text-align: right; font-weight: bold; white-space: nowrap; }
          .tx th.tx-amt { text-align: right; }
          .tx-total td { font-weight: bold; background: #f4f7fa; border-top: 1pt solid #9db2c3; }
          .note { color: #465769; font-size: 9pt; margin: 6mm 0 0; }
        </style></head><body>%s</body></html>
        """
        .formatted(label("en", "vi"), title, body);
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
        .append(
            escape(
                method == null || method.isBlank()
                    ? label("Not recorded", "Chưa ghi nhận")
                    : method))
        .append("</td><td>")
        .append(
            escape(
                reference == null || reference.isBlank()
                    ? label("Not recorded", "Chưa ghi nhận")
                    : reference))
        .append("</td><td class=\"tx-amt\">")
        .append(escape(amount))
        .append("</td></tr>");
  }

  private static String label(String en, String vi) {
    return "vi"
            .equals(org.springframework.context.i18n.LocaleContextHolder.getLocale().getLanguage())
        ? vi
        : en;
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
      return label("Bank transfer", "Chuyển khoản");
    }
    return method.trim();
  }

  private static void row(StringBuilder body, String label, String value) {
    body.append("<tr><td class=\"label\">")
        .append(escape(label))
        .append("</td><td class=\"value\">")
        .append(
            escape(
                value == null || value.isBlank() ? label("Not recorded", "Chưa ghi nhận") : value))
        .append("</td></tr>");
  }

  private static String money(BigDecimal amount) {
    if (amount == null) {
      return label("Not recorded", "Chưa ghi nhận");
    }
    NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
    format.setMaximumFractionDigits(0);
    return format.format(amount.setScale(0, RoundingMode.HALF_UP)) + " VND";
  }

  private static String format(Instant instant) {
    return instant == null
        ? label("Not recorded", "Chưa ghi nhận")
        : DATE.format(instant.atZone(VN_ZONE));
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
