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
import java.util.List;
import java.util.Locale;

/** Shared OpenHTMLtoPDF rendering and formatting helpers for contract payment documents. */
final class ContractPdfDocumentSupport {

  private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

  private ContractPdfDocumentSupport() {}

  static byte[] renderPdf(String html) throws IOException {
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PdfRendererBuilder builder = new PdfRendererBuilder();
      builder.useFastMode();
      registerFont(builder, "Regular", 400);
      registerFont(builder, "Bold", 700);
      builder.withHtmlContent(html, null);
      builder.toStream(out);
      builder.run();
      return out.toByteArray();
    }
  }

  private static void registerFont(PdfRendererBuilder builder, String style, int weight) {
    String path = "/fonts/payment-document/SdiReceiptSans-" + style + ".ttf";
    if (ContractPdfDocumentSupport.class.getResource(path) == null) {
      return;
    }
    builder.useFont(
        () -> ContractPdfDocumentSupport.class.getResourceAsStream(path),
        "Receipt Sans",
        weight,
        PdfRendererBuilder.FontStyle.NORMAL,
        true);
  }

  static String formatEngagementScope(
      ServiceRequest request, int assetCount, int activeOccurrenceCount) {
    boolean recurring =
        request != null && request.getRequestType() == ServiceRequest.RequestType.RECURRING;
    int normalizedFlights = Math.max(1, activeOccurrenceCount);
    int normalizedAssets = Math.max(1, assetCount);
    String flightWord = normalizedFlights == 1 ? "1 flight" : normalizedFlights + " flights";
    if (recurring) {
      return normalizedAssets > 1
          ? "Recurring (" + flightWord + " across " + normalizedAssets + " assets)"
          : "Recurring (" + flightWord + ")";
    }
    return normalizedAssets > 1
        ? "One-time (" + flightWord + " across " + normalizedAssets + " assets)"
        : "One-time (" + flightWord + ")";
  }

  static void assetListRow(StringBuilder body, String label, List<String> assetLabels) {
    body.append("<tr><td class=\"label\">")
        .append(escape(label))
        .append("</td><td class=\"value\">");
    for (int i = 0; i < assetLabels.size(); i++) {
      body.append("<div class=\"asset-item\">")
          .append(i + 1)
          .append(". ")
          .append(escape(assetLabels.get(i)))
          .append("</div>");
    }
    body.append("</td></tr>");
  }

  static String formatMethod(String method) {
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

  static void row(StringBuilder body, String label, String value) {
    body.append("<tr><td class=\"label\">")
        .append(escape(label))
        .append("</td><td class=\"value\">")
        .append(escape(value == null || value.isBlank() ? "Not recorded" : value))
        .append("</td></tr>");
  }

  static String money(BigDecimal amount) {
    if (amount == null) {
      return "Not recorded";
    }
    NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
    format.setMaximumFractionDigits(0);
    format.setMinimumFractionDigits(0);
    return format.format(amount.setScale(0, RoundingMode.HALF_UP)) + " VND";
  }

  static String formatIct(Instant instant) {
    return instant == null ? "Not recorded" : DATE.format(instant.atZone(VN_ZONE)) + " (ICT)";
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
