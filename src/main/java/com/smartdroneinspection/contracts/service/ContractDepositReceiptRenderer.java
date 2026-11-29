package com.smartdroneinspection.contracts.service;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Renders an official PDF receipt confirming a settled online contract deposit. */
final class ContractDepositReceiptRenderer {

  private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

  private ContractDepositReceiptRenderer() {}

  static byte[] render(
      ServiceRequest request,
      String assetLabel,
      String customerLabel,
      BigDecimal totalContractVnd,
      int activeOccurrenceCount)
      throws IOException {
    String html =
        toHtml(request, assetLabel, customerLabel, totalContractVnd, activeOccurrenceCount);
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PdfRendererBuilder builder = new PdfRendererBuilder();
      builder.useFastMode();
      builder.withHtmlContent(html, null);
      builder.toStream(out);
      builder.run();
      return out.toByteArray();
    }
  }

  static String defaultFileName(ServiceRequest request) {
    String prefix =
        request != null && request.getId() != null
            ? request.getId().toString().substring(0, 8)
            : "deposit";
    return "contract-deposit-receipt-" + prefix + ".pdf";
  }

  private static String toHtml(
      ServiceRequest request,
      String assetLabel,
      String customerLabel,
      BigDecimal totalContractVnd,
      int activeOccurrenceCount) {
    String title = "Contract deposit receipt";
    StringBuilder body = new StringBuilder();
    body.append("<h1>").append(escape(title)).append("</h1>");
    body.append(
        "<p class=\"sub\">This document confirms a verified upfront contract deposit. "
            + "It is not an electronic VAT invoice.</p>");

    body.append("<h2>Contract details</h2><table class=\"meta\">");
    row(body, "Document reference", defaultFileName(request));
    row(body, "Service request", request.getDescription());
    row(body, "Asset", assetLabel);
    row(body, "Billed to", customerLabel);
    row(
        body,
        "Engagement scope",
        activeOccurrenceCount > 1
            ? "Recurring (" + activeOccurrenceCount + " flights)"
            : "One-time (1 flight)");
    body.append("</table>");

    body.append("<h2>Amounts</h2><table class=\"meta\">");
    row(body, "Contract total (100%)", money(totalContractVnd));
    row(body, "Deposit rate", request.getDepositRate().stripTrailingZeros().toPlainString() + "%");
    row(body, "Deposit amount paid", money(request.getDepositAmount()));
    row(body, "Deposit policy", "Non-refundable once contract is signed");
    body.append("</table>");

    body.append("<h2>Settlement verification</h2><table class=\"meta\">");
    row(body, "Deposit status", request.getDepositStatus().name());
    row(body, "Payment method", formatMethod(request.getDepositMethod()));
    if (request.getDepositOrderCode() != null) {
      row(body, "Gateway order code", String.valueOf(request.getDepositOrderCode()));
    }
    row(body, "Transaction reference", request.getDepositReference());
    row(body, "Confirmed at", format(request.getDepositConfirmedAt()));
    body.append("</table>");

    return """
        <!DOCTYPE html>
        <html><head><meta charset="utf-8"/><title>%s</title>
        <style>
          @page { size: A4; margin: 22mm 18mm; }
          body { font-family: sans-serif; font-size: 10.5pt; color: #1c1c1c; }
          h1 { font-size: 18pt; margin: 0 0 2mm 0; color: #12324f; }
          h2 { font-size: 12pt; margin: 8mm 0 2mm 0; color: #12324f; }
          .sub { margin: 0 0 6mm 0; color: #555; }
          table.meta { width: 100%%; border-collapse: collapse; }
          table.meta td { border-bottom: 0.4pt solid #cfcfcf; padding: 2mm 1mm; vertical-align: top; }
          td.label { width: 42%%; color: #555; }
          td.value { font-weight: 600; }
        </style></head><body>%s</body></html>
        """
        .formatted(escape(title), body);
  }

  private static String formatMethod(String method) {
    if (method == null) {
      return "Online payment";
    }
    return switch (method.trim().toUpperCase(Locale.ROOT)) {
      case "SEPAY" -> "Sepay (VietQR)";
      case "VNPAY" -> "VNPay";
      case "NONE" -> "Waived (0%)";
      default -> method;
    };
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
    format.setMinimumFractionDigits(0);
    return format.format(amount.setScale(0, RoundingMode.HALF_UP)) + " VND";
  }

  private static String format(Instant instant) {
    return instant == null ? "Not recorded" : DATE.format(instant.atZone(VN_ZONE)) + " (ICT)";
  }

  private static String escape(String value) {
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
