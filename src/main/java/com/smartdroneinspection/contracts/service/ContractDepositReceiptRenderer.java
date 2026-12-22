package com.smartdroneinspection.contracts.service;

import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.assetListRow;
import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.escape;
import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.formatEngagementScope;
import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.formatIct;
import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.formatMethod;
import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.money;
import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.renderPdf;
import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.row;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

/** Renders an official PDF receipt confirming a settled online contract deposit. */
final class ContractDepositReceiptRenderer {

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
    return renderPdf(html);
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
    row(
        body,
        "Deposit policy",
        "Allocated to contracted flights. An approved full refund includes the allocated deposit.");
    body.append("</table>");

    body.append("<h2>Settlement verification</h2><table class=\"meta\">");
    row(body, "Deposit status", request.getDepositStatus().name());
    row(body, "Payment method", formatMethod(request.getDepositMethod()));
    if (request.getDepositOrderCode() != null) {
      row(body, "Gateway order code", String.valueOf(request.getDepositOrderCode()));
    }
    row(body, "Transaction reference", request.getDepositReference());
    row(body, "Confirmed at", formatIct(request.getDepositConfirmedAt()));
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
}
