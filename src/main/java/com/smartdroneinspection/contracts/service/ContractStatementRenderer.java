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
      Map<UUID, String> occurrenceAssetLabels,
      BigDecimal depositRefunds)
      throws IOException {
    String html =
        toHtml(
            request,
            assetLabels == null ? List.of() : assetLabels,
            customerLabel,
            totalContractVnd,
            assetCount,
            occurrences == null ? List.of() : occurrences,
            occurrenceAssetLabels == null ? Map.of() : occurrenceAssetLabels,
            depositRefunds);
    return renderPdf(html);
  }

  static String toHtml(
      ServiceRequest request,
      List<String> assetLabels,
      String customerLabel,
      BigDecimal totalContractVnd,
      int assetCount,
      List<ServiceRequestOccurrence> occurrences,
      Map<UUID, String> occurrenceAssetLabels,
      BigDecimal depositRefunds) {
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
            .reduce(depositRefunds, BigDecimal::add);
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
    body.append("<table class=\"summary\"><tr>")
        .append(
            "<td><div class=\"summary-label\">Tổng đã thanh toán</div><div class=\"summary-amount\">")
        .append(escape(money(totalPaidToDate)))
        .append("</div></td>")
        .append(
            "<td style=\"text-align:right;\"><div class=\"summary-label\">Còn lại theo hợp đồng</div><div class=\"summary-amount\">")
        .append(escape(money(remainingDue)))
        .append("</div></td></tr></table>");

    body.append("<h2>Thông tin hợp đồng</h2><table class=\"meta\">");
    if (normalizedAssets.size() > 1) {
      assetListRow(body, "Công trình (" + normalizedAssets.size() + ")", normalizedAssets);
    } else {
      row(body, "Công trình", normalizedAssets.isEmpty() ? null : normalizedAssets.getFirst());
    }
    row(body, "Khách hàng", customerLabel);
    row(
        body,
        "Phạm vi kiểm định",
        formatEngagementScope(request, resolvedAssetCount, activeFlightCount));
    body.append("</table>");

    body.append("<h2>Tổng hợp thanh toán</h2><table class=\"meta\">");
    row(body, "Tổng giá trị hợp đồng", money(effectiveContractTotal));
    if (request != null && request.getDepositRate() != null) {
      String depositLabel =
          "Tiền đặt cọc (" + request.getDepositRate().stripTrailingZeros().toPlainString() + "%)";
      String depositState =
          depositPaid
              ? money(depositPaidAmount)
                  + " · "
                  + formatMethod(request.getDepositMethod())
                  + " · "
                  + formatIct(request.getDepositConfirmedAt())
              : "Chờ thanh toán (" + money(request.getDepositAmount()) + ")";
      row(body, depositLabel, depositState);
    }
    row(body, "Đã thu ngoài tiền cọc", money(settledBalances));
    if (refunded.signum() > 0) {
      row(body, "Số tiền đã hoàn", money(refunded));
      row(body, "Thực trả sau hoàn tiền", money(totalPaidToDate.subtract(refunded)));
    }
    body.append("</table>");

    if (!activeOccurrences.isEmpty()) {
      body.append("<h2>Chi tiết theo đợt bay</h2>");
      body.append("<table class=\"items\"><thead><tr>")
          .append("<th style=\"width:22%\">Đợt bay</th>")
          .append("<th class=\"num\">Giá trị</th>")
          .append("<th class=\"num\">Đặt cọc</th>")
          .append("<th class=\"num\">Phần còn lại</th>")
          .append("<th>Trạng thái giao dịch</th>")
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
                ? "Đã thanh toán · " + formatMethod(occ.getPaymentMethod())
                : occ.getPaymentStatus()
                        == ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE
                    ? "Chờ thanh toán"
                    : "Chưa cần thanh toán";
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
            .append(escape(verification));
        if (paid) {
          body.append("<br/><span style=\"white-space:nowrap\">")
              .append(escape(formatIct(occ.getPaymentConfirmedAt())))
              .append("</span>");
        }
        body.append("</td>").append("</tr>");
      }
      body.append("</tbody></table>");
    }

    return ContractPdfDocumentSupport.document(
        "Bảng kê hợp đồng", docRef, request == null ? null : request.getId(), body);
  }

  private static BigDecimal resolveOccurrenceSettlementAmount(
      ServiceRequestOccurrence occ, boolean depositPaid) {
    if (depositPaid && occ.getBalanceAmount() != null) {
      return occ.getBalanceAmount();
    }
    return occ.getTotalPrice() != null ? occ.getTotalPrice() : BigDecimal.ZERO;
  }
}
