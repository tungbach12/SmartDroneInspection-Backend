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
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Renders a consolidated Contract Billing Statement PDF combining the upfront contract deposit and
 * all flight settlement balances for a ServiceRequest.
 */
final class ContractStatementRenderer {

  private ContractStatementRenderer() {}

  static String defaultFileName(ServiceRequest request) {
    String prefix =
        request != null && request.getId() != null
            ? request.getId().toString().substring(0, 8)
            : "contract";
    return "contract-statement-" + prefix + ".pdf";
  }

  static byte[] render(
      ServiceRequest request,
      List<String> assetLabels,
      String customerLabel,
      BigDecimal totalContractVnd,
      int assetCount,
      List<ServiceRequestOccurrence> occurrences,
      Map<UUID, String> occurrenceAssetLabels)
      throws IOException {
    String html =
        toHtml(
            request,
            assetLabels == null ? List.of() : assetLabels,
            customerLabel,
            totalContractVnd,
            assetCount,
            occurrences == null ? List.of() : occurrences,
            occurrenceAssetLabels == null ? Map.of() : occurrenceAssetLabels);
    return renderPdf(html);
  }

  static String toHtml(
      ServiceRequest request,
      List<String> assetLabels,
      String customerLabel,
      BigDecimal totalContractVnd,
      int assetCount,
      List<ServiceRequestOccurrence> occurrences,
      Map<UUID, String> occurrenceAssetLabels) {
    List<String> normalizedAssets =
        assetLabels.stream().filter(label -> label != null && !label.isBlank()).toList();
    List<ServiceRequestOccurrence> activeOccurrences =
        occurrences.stream()
            .filter(occ -> occ.getStatus() != ServiceRequestOccurrence.OccurrenceStatus.CANCELLED)
            .toList();
    int resolvedAssetCount = Math.max(Math.max(1, assetCount), normalizedAssets.size());
    int activeFlightCount = Math.max(1, activeOccurrences.size());

    boolean depositPaid = request != null && request.isDepositPaid();
    BigDecimal depositPaidAmount =
        depositPaid && request.getDepositAmount() != null
            ? request.getDepositAmount()
            : BigDecimal.ZERO;
    BigDecimal settledBalances =
        activeOccurrences.stream()
            .filter(
                occ ->
                    occ.getPaymentStatus() == ServiceRequestOccurrence.OccurrencePaymentStatus.PAID)
            .map(occ -> resolveOccurrenceSettlementAmount(occ, depositPaid))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal totalPaidToDate = depositPaidAmount.add(settledBalances);
    BigDecimal refunded =
        activeOccurrences.stream()
            .map(ServiceRequestOccurrence::getRefundedAmount)
            .filter(java.util.Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal effectiveContractTotal =
        totalContractVnd != null && totalContractVnd.signum() > 0
            ? totalContractVnd
            : activeOccurrences.stream()
                .map(ServiceRequestOccurrence::getTotalPrice)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal remainingDue = effectiveContractTotal.subtract(totalPaidToDate).max(BigDecimal.ZERO);

    String docRef =
        "SDI-STMT-"
            + (request != null && request.getId() != null
                ? request.getId().toString().substring(0, 8).toUpperCase()
                : "CONTRACT");

    StringBuilder body = new StringBuilder();
    body.append("<div class=\"brand\">SmartDroneInspection</div>");
    body.append("<h1>Contract billing statement</h1>");
    body.append(
        "<p class=\"sub\">Consolidated record of upfront contract deposit and per-flight settlements. "
            + "This document is not an electronic VAT invoice.</p>");

    body.append("<table class=\"summary\"><tr>")
        .append(
            "<td><div class=\"summary-label\">Total paid to date</div><div class=\"summary-amount\">")
        .append(escape(money(totalPaidToDate)))
        .append("</div></td>")
        .append(
            "<td style=\"text-align:right;\"><div class=\"summary-label\">Remaining balance</div><div class=\"summary-amount\">")
        .append(escape(money(remainingDue)))
        .append("</div></td></tr></table>");

    body.append("<h2>Contract details</h2><table class=\"meta\">");
    row(body, "Document reference", docRef);
    row(body, "Service request", request != null ? request.getDescription() : null);
    if (normalizedAssets.size() > 1) {
      assetListRow(body, "Assets (" + normalizedAssets.size() + ")", normalizedAssets);
    } else {
      row(body, "Asset", normalizedAssets.isEmpty() ? null : normalizedAssets.getFirst());
    }
    row(body, "Billed to", customerLabel);
    row(
        body,
        "Engagement scope",
        formatEngagementScope(request, resolvedAssetCount, activeFlightCount));
    body.append("</table>");

    body.append("<h2>Financial summary</h2><table class=\"meta\">");
    row(body, "Contract total (100%)", money(effectiveContractTotal));
    if (request != null && request.getDepositRate() != null) {
      String depositLabel =
          "Upfront deposit ("
              + request.getDepositRate().stripTrailingZeros().toPlainString()
              + "%)";
      String depositState =
          depositPaid
              ? money(depositPaidAmount)
                  + " · "
                  + formatMethod(request.getDepositMethod())
                  + " · "
                  + formatIct(request.getDepositConfirmedAt())
              : "Pending (" + money(request.getDepositAmount()) + ")";
      row(body, depositLabel, depositState);
    }
    row(body, "Flight settlements collected", money(settledBalances));
    row(body, "Total paid to date", money(totalPaidToDate));
    row(body, "Refunds completed", money(refunded));
    row(body, "Net paid after refunds", money(totalPaidToDate.subtract(refunded)));
    row(body, "Statement generated", formatIct(com.smartdroneinspection.shared.DemoClock.now()));
    row(body, "Remaining balance", money(remainingDue));
    body.append("</table>");

    if (!activeOccurrences.isEmpty()) {
      body.append("<h2>Flight settlement breakdown</h2>");
      body.append("<table class=\"items\"><thead><tr>")
          .append("<th>Flight</th>")
          .append("<th class=\"num\">Order</th>")
          .append("<th class=\"num\">Deposit</th>")
          .append("<th class=\"num\">Settlement</th>")
          .append("<th>Status &amp; verification</th>")
          .append("</tr></thead><tbody>");
      for (ServiceRequestOccurrence occ : activeOccurrences) {
        boolean paid =
            occ.getPaymentStatus() == ServiceRequestOccurrence.OccurrencePaymentStatus.PAID;
        BigDecimal occOrder = occ.getTotalPrice() != null ? occ.getTotalPrice() : BigDecimal.ZERO;
        BigDecimal occDeposit =
            depositPaid && occ.getDepositAmount() != null
                ? occ.getDepositAmount()
                : BigDecimal.ZERO;
        BigDecimal occSettlement = resolveOccurrenceSettlementAmount(occ, depositPaid);
        String occAsset = occurrenceAssetLabels.get(occ.getId());
        String flightLabel =
            "#"
                + occ.getOccurrenceIndex()
                + (occAsset != null && !occAsset.isBlank() ? " · " + occAsset : "");
        String verification =
            paid
                ? "PAID · "
                    + formatMethod(occ.getPaymentMethod())
                    + " · "
                    + formatIct(occ.getPaymentConfirmedAt())
                : occ.getPaymentStatus().name();
        if (paid && occ.getPaymentReference() != null)
          verification += " · " + occ.getPaymentReference();
        if (occ.getRefundedAmount() != null && occ.getRefundedAmount().signum() > 0) {
          verification += " · " + occ.getSettlementStatus() + " " + money(occ.getRefundedAmount());
          for (var refund : occ.getRefunds()) {
            if (refund.getCompletedAt() != null && refund.getReference() != null)
              verification += " · " + refund.getReference();
          }
        }
        body.append("<tr>")
            .append("<td>")
            .append(escape(flightLabel))
            .append("</td>")
            .append("<td class=\"num\">")
            .append(escape(money(occOrder)))
            .append("</td>")
            .append("<td class=\"num\">")
            .append(escape(money(occDeposit)))
            .append("</td>")
            .append("<td class=\"num\">")
            .append(escape(money(occSettlement)))
            .append("</td>")
            .append("<td>")
            .append(escape(verification))
            .append("</td>")
            .append("</tr>");
      }
      body.append("</tbody></table>");
    }

    return """
        <!DOCTYPE html>
        <html lang="en"><head><meta charset="utf-8"/><title>%s</title>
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
          td.value { font-weight: bold; }
          .asset-item { margin-bottom: 0.9mm; }
          .asset-item:last-child { margin-bottom: 0; }
          table.items th { background: #f3f6f9; color: #12324f; font-size: 8.8pt; text-align: left; padding: 2mm 1.5mm; border-bottom: 0.8pt solid #c4d1dd; }
          table.items td { padding: 2mm 1.5mm; border-bottom: 0.4pt solid #e2e8ef; vertical-align: top; font-size: 9.2pt; }
          table.items th.num, table.items td.num { text-align: right; white-space: nowrap; }
          table.items tr { page-break-inside: avoid; }
        </style></head><body>%s</body></html>
        """
        .formatted("Contract billing statement", body);
  }

  private static BigDecimal resolveOccurrenceSettlementAmount(
      ServiceRequestOccurrence occ, boolean depositPaid) {
    if (occ.getPaymentStatus() == ServiceRequestOccurrence.OccurrencePaymentStatus.PAID
        && occ.getCapturedSettlement() != null) return occ.getCapturedSettlement();
    if (depositPaid && occ.getBalanceAmount() != null) {
      return occ.getBalanceAmount();
    }
    return occ.getTotalPrice() != null ? occ.getTotalPrice() : BigDecimal.ZERO;
  }
}
