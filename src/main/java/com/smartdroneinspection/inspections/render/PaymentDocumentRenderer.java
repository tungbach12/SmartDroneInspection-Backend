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
      BigDecimal refunded) {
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
          BigDecimal.ZERO);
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
    String title = receipt ? "Payment receipt" : "Payment notice";
    String amountLabel =
        hasTwoPayments ? "Total paid (2 payments)" : receipt ? "Total paid" : "Amount due";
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

    body.append("<h2>Inspection details</h2><table class=\"meta\">");
    row(body, "Document reference", details.documentRef());
    row(body, "Report reference", details.reportReference());
    row(body, "Asset", details.assetLabel());
    row(body, "Billed to", details.organizationLabel());
    if (hasTwoPayments) {
      row(body, "Payment status", details.paymentStatus());
    }
    body.append("</table>");

    body.append("<h2>Payment breakdown</h2><table class=\"meta\">");
    row(body, "Contract total", money(details.totalAmount()));
    if (receipt && details.refunded() != null && details.refunded().signum() > 0) {
      row(body, "Refunded", money(details.refunded()));
      row(body, "Net paid", money(details.totalAmount().subtract(details.refunded())));
    }
    if (details.paidDeposit() != null) {
      row(body, "Deposit paid", money(details.paidDeposit()));
      row(body, receipt ? "Final payment" : "Remaining balance", money(details.balanceAmount()));
    }
    body.append("</table>");

    if (hasTwoPayments) {
      body.append("<h2>Payment transactions</h2><table class=\"tx\">")
          .append(
              "<thead><tr><th class=\"tx-stage\">Payment</th><th class=\"tx-date\">Paid at"
                  + " (ICT)</th><th class=\"tx-method\">Method</th><th class=\"tx-ref\">Order /"
                  + " Ref</th><th class=\"tx-amt\">Amount</th></tr></thead><tbody>");
      txRow(
          body,
          "Deposit",
          format(details.depositPaidAt()),
          methodLabel(details.depositPaymentMethod()),
          details.depositPaymentReference(),
          money(details.paidDeposit()));
      txRow(
          body,
          "Final balance",
          format(details.paidAt()),
          methodLabel(details.paymentMethod()),
          details.paymentReference(),
          money(details.balanceAmount()));
      body.append("<tr class=\"tx-total\"><td colspan=\"4\">Total paid</td><td class=\"tx-amt\">")
          .append(escape(money(details.totalAmount())))
          .append("</td></tr></tbody></table>");
    } else {
      body.append("<h2>Settlement details</h2><table class=\"meta\">");
      row(body, "Payment status", details.paymentStatus());
      if (receipt) {
        row(body, "Paid at (ICT)", format(details.paidAt()));
        row(body, "Method", methodLabel(details.paymentMethod()));
        row(body, "Transaction reference", details.paymentReference());
      } else {
        if (details.dueAt() != null) {
          row(body, "Payment due by (ICT)", format(details.dueAt()));
        }
        if (details.overdue()) {
          row(
              body,
              "Notice",
              "The payment deadline has passed. Please settle the outstanding amount or contact"
                  + " your service manager.");
        }
      }
      body.append("</table>");
    }
    body.append("<p class=\"note\">This document is not a tax invoice.</p>");

    return """
        <!DOCTYPE html>
        <html lang="en"><head><meta charset="utf-8"/><title>%s</title>
        <style>
          @page { size: A4; margin: 19mm 18mm; }
          body { font-family: 'Receipt Sans', sans-serif; font-size: 10.5pt; color: #182431; }
          .brand { color: #365b79; font-size: 11pt; font-weight: bold; }
          h1 { font-size: 25pt; margin: 2mm 0 5mm; color: #12324f; }
          h2 { font-size: 12pt; margin: 6mm 0 1.5mm; color: #12324f; page-break-after: avoid; }
          table { width: 100%%; border-collapse: collapse; table-layout: fixed; }
          .summary { background: #eaf1f7; color: #12324f; font-weight: bold; }
          .summary td { padding: 4mm; }
          .summary-amount { font-size: 18pt; text-align: right; }
          .meta td { border-bottom: 0.5pt solid #d5dfe7; padding: 2mm 1mm; vertical-align: top; }
          .meta tr { page-break-inside: avoid; }
          td.label { width: 36%%; color: #465769; }
          td.value { font-weight: bold; word-wrap: break-word; }
          .tx { font-size: 9pt; }
          .tx th { text-align: left; color: #465769; border-bottom: 1pt solid #9db2c3; padding: 2mm 1mm; }
          .tx td { border-bottom: 0.5pt solid #d5dfe7; padding: 2mm 1mm; vertical-align: top; word-wrap: break-word; }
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
        .append(escape(method == null || method.isBlank() ? "Not recorded" : method))
        .append("</td><td>")
        .append(escape(reference == null || reference.isBlank() ? "Not recorded" : reference))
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
      return "Bank transfer";
    }
    return method.trim();
  }

  private static void row(StringBuilder body, String label, String value) {
    body.append("<tr><td class=\"label\">")
        .append(escape(label))
        .append("</td><td class=\"value\">")
        .append(escape(value == null || value.isBlank() ? "Not recorded" : value))
        .append("</td></tr>");
  }

  private static String money(BigDecimal amount) {
    if (amount == null) {
      return "Not recorded";
    }
    NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
    format.setMaximumFractionDigits(0);
    return format.format(amount.setScale(0, RoundingMode.HALF_UP)) + " VND";
  }

  private static String format(Instant instant) {
    return instant == null ? "Not recorded" : DATE.format(instant.atZone(VN_ZONE));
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
