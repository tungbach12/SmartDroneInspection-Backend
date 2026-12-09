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
    List<String> assetLabels =
        assetLabel == null || assetLabel.isBlank() ? List.of() : List.of(assetLabel);
    return render(
        request,
        assetLabels,
        customerLabel,
        totalContractVnd,
        Math.max(1, assetLabels.size()),
        activeOccurrenceCount);
  }

  static byte[] render(
      ServiceRequest request,
      List<String> assetLabels,
      String customerLabel,
      BigDecimal totalContractVnd,
      int assetCount,
      int activeOccurrenceCount)
      throws IOException {
    String html =
        toHtml(
            request,
            assetLabels == null ? List.of() : assetLabels,
            customerLabel,
            totalContractVnd,
            assetCount,
            activeOccurrenceCount);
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
    if (ContractDepositReceiptRenderer.class.getResource(path) == null) {
      return;
    }
    builder.useFont(
        () -> ContractDepositReceiptRenderer.class.getResourceAsStream(path),
        "Receipt Sans",
        weight,
        PdfRendererBuilder.FontStyle.NORMAL,
        true);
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
      List<String> assetLabels,
      String customerLabel,
      BigDecimal totalContractVnd,
      int assetCount,
      int activeOccurrenceCount) {
    List<String> normalizedAssets =
        assetLabels.stream().filter(label -> label != null && !label.isBlank()).toList();
    int resolvedAssetCount = Math.max(Math.max(1, assetCount), normalizedAssets.size());
    String title = "Contract deposit receipt";
    StringBuilder body = new StringBuilder();
    body.append("<h1>").append(escape(title)).append("</h1>");
    body.append(
        "<p class=\"sub\">This document confirms a verified upfront contract deposit. "
            + "It is not an electronic VAT invoice.</p>");

    body.append("<h2>Contract details</h2><table class=\"meta\">");
    row(body, "Document reference", defaultFileName(request));
    row(body, "Service request", request.getDescription());
    if (normalizedAssets.size() > 1) {
      assetListRow(body, "Assets (" + normalizedAssets.size() + ")", normalizedAssets);
    } else {
      row(body, "Asset", normalizedAssets.isEmpty() ? null : normalizedAssets.getFirst());
    }
    row(body, "Billed to", customerLabel);
    row(
        body,
        "Engagement scope",
        formatEngagementScope(request, resolvedAssetCount, activeOccurrenceCount));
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
          body { font-family: 'Receipt Sans', sans-serif; font-size: 10.5pt; color: #1c1c1c; }
          h1 { font-size: 18pt; margin: 0 0 2mm 0; color: #12324f; }
          h2 { font-size: 12pt; margin: 8mm 0 2mm 0; color: #12324f; }
          .sub { margin: 0 0 6mm 0; color: #555; }
          table.meta { width: 100%%; border-collapse: collapse; }
          table.meta td { border-bottom: 0.4pt solid #cfcfcf; padding: 2mm 1mm; vertical-align: top; }
          td.label { width: 42%%; color: #555; }
          td.value { font-weight: 600; }
          .asset-item { margin-bottom: 0.9mm; }
          .asset-item:last-child { margin-bottom: 0; }
        </style></head><body>%s</body></html>
        """
        .formatted(escape(title), body);
  }

  private static String formatEngagementScope(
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

  private static void assetListRow(StringBuilder body, String label, List<String> assetLabels) {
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
