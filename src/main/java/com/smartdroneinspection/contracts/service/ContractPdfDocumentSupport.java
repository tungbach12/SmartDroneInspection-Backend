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
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

  private ContractPdfDocumentSupport() {}

  static String code(java.util.UUID id) {
    return id.toString().substring(0, 8).toUpperCase(Locale.ROOT);
  }

  static String summary(String label, BigDecimal amount) {
    return "<table class=\"summary\"><tr><td>"
        + escape(label)
        + "</td><td class=\"summary-amount\" style=\"text-align:right\">"
        + money(amount)
        + "</td></tr></table>";
  }

  static String document(String title, String reference, java.util.UUID order, StringBuilder body) {
    return """
        <!DOCTYPE html>
        <html lang="vi"><head><meta charset="utf-8"/><title>%s</title>
        <style>
          @page { size: A4; margin: 18mm 16mm; }
          body { font-family: 'Receipt Sans', sans-serif; font-size: 10pt; color: #182431; }
          .brand { color: #365b79; font-size: 10.5pt; font-weight: bold; }
          h1 { font-size: 20pt; margin: 1.5mm 0 2mm; color: #12324f; }
          h2 { font-size: 11.5pt; margin: 6mm 0 1.5mm; color: #12324f; page-break-after: avoid; }
          .sub { margin: 0 0 4.5mm; color: #465769; font-size: 9.2pt; }
          table { width: 100%%; border-collapse: collapse; }
          .summary { background: #eaf1f7; color: #12324f; margin-bottom: 4mm; }
          .summary td { padding: 3.5mm 4mm; }
          .summary-label { font-size: 9pt; color: #465769; }
          .summary-amount { font-size: 14.5pt; font-weight: bold; margin-top: 0.5mm; }
          table.meta td { border-bottom: 0.4pt solid #d5dfe7; padding: 1.8mm 1mm; vertical-align: top; }
          td.label { width: 38%%; color: #465769; }
          td.value { font-weight: bold; word-wrap: break-word; }
          table.meta tr { page-break-inside: avoid; }
          .note { font-size: 9pt; color: #465769; border-top: 0.5pt solid #d5dfe7; margin-top: 8mm; padding-top: 3mm; }
          .asset-item { margin-bottom: 0.9mm; }
          .asset-item:last-child { margin-bottom: 0; }
          table.items th { background: #f3f6f9; color: #12324f; font-size: 8.8pt; text-align: left; padding: 2mm 1.5mm; border-bottom: 0.8pt solid #c4d1dd; }
          table.items td { padding: 2mm 1.5mm; border-bottom: 0.4pt solid #e2e8ef; vertical-align: top; font-size: 9.2pt; }
          table.items th.num, table.items td.num { text-align: right; white-space: nowrap; }
          table.items { -fs-table-paginate: paginate; }
          table.items td { word-wrap: break-word; }
          table.items tr { page-break-inside: avoid; }
        </style></head><body><div class="brand">SmartDroneInspection</div><h1>%s</h1><div class="sub">%s · Mã đơn %s</div>%s<p class="note">Xuất lúc %s · Chứng từ này không thay thế hóa đơn giá trị gia tăng.</p></body></html>
        """
        .formatted(
            escape(title),
            escape(title),
            escape(reference),
            order == null ? "—" : code(order),
            body,
            formatIct(Instant.now()));
  }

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
    String scope = recurring ? "Định kỳ" : "Một lần";
    String assets = normalizedAssets > 1 ? " tại " + normalizedAssets + " công trình" : "";
    return scope + " (" + normalizedFlights + " đợt bay" + assets + ")";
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
      return "Thanh toán trực tuyến";
    }
    return switch (method.trim().toUpperCase(Locale.ROOT)) {
      case "SEPAY" -> "Sepay (VietQR)";
      case "VNPAY" -> "VNPay";
      case "MANUAL_WIRE" -> "Chuyển khoản ngân hàng";
      case "NONE" -> "Miễn đặt cọc (0%)";
      default -> method;
    };
  }

  static void row(StringBuilder body, String label, String value) {
    body.append("<tr><td class=\"label\">")
        .append(escape(label))
        .append("</td><td class=\"value\">")
        .append(escape(value == null || value.isBlank() ? "Chưa ghi nhận" : value))
        .append("</td></tr>");
  }

  static String money(BigDecimal amount) {
    if (amount == null) {
      return "Chưa ghi nhận";
    }
    NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
    format.setMaximumFractionDigits(0);
    format.setMinimumFractionDigits(0);
    return format.format(amount.setScale(0, RoundingMode.HALF_UP)) + " đ";
  }

  static String formatIct(Instant instant) {
    return instant == null ? "Chưa ghi nhận" : DATE.format(instant.atZone(VN_ZONE)) + " (GMT+7)";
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
