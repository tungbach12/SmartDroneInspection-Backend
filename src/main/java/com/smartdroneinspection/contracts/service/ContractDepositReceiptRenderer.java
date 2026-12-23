package com.smartdroneinspection.contracts.service;

import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.assetListRow;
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
    String title = "Biên lai đặt cọc";
    StringBuilder body = new StringBuilder();
    body.append(
        ContractPdfDocumentSupport.summary(
            "Tiền đặt cọc đã thanh toán ("
                + request.getDepositRate().stripTrailingZeros().toPlainString()
                + "%)",
            request.getDepositAmount()));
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
        formatEngagementScope(request, resolvedAssetCount, activeOccurrenceCount));
    row(body, "Tổng giá trị hợp đồng", money(totalContractVnd));
    body.append("</table><h2>Thông tin giao dịch</h2><table class=\"meta\">");
    row(body, "Phương thức thanh toán", formatMethod(request.getDepositMethod()));
    if (request.getDepositOrderCode() != null) {
      row(body, "Mã đơn tại cổng thanh toán", String.valueOf(request.getDepositOrderCode()));
    }
    row(body, "Mã giao dịch", request.getDepositReference());
    row(body, "Thời gian xác nhận", formatIct(request.getDepositConfirmedAt()));
    body.append("</table>");

    return ContractPdfDocumentSupport.document(
        title,
        "SDI-DEP-" + ContractPdfDocumentSupport.code(request.getId()),
        request.getId(),
        body);
  }
}
