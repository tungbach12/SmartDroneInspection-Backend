package com.smartdroneinspection.contracts.service;

import static com.smartdroneinspection.contracts.service.ContractPdfDocumentSupport.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record RefundConfirmationRenderer(
    UUID id,
    UUID order,
    String customer,
    String project,
    BigDecimal amount,
    BigDecimal deposit,
    BigDecimal balance,
    Instant transferredAt,
    String reference) {
  byte[] render() throws IOException {
    StringBuilder body = new StringBuilder(summary("Số tiền đã hoàn", amount));
    body.append("<h2>Thông tin hoàn tiền</h2><table class=\"meta\">");
    row(body, "Khách hàng", customer);
    if (project != null && !project.isBlank()) row(body, "Công trình", project);
    row(body, "Thời gian hoàn tiền", formatIct(transferredAt));
    row(body, "Mã chuyển khoản", reference);
    body.append("</table>");
    if (deposit != null && balance != null && deposit.signum() > 0 && balance.signum() > 0) {
      body.append("<h2>Chi tiết khoản hoàn</h2><table class=\"meta\">");
      row(body, "Hoàn tiền đặt cọc", money(deposit));
      row(body, "Hoàn phần còn lại", money(balance));
      body.append("</table>");
    }
    return renderPdf(document("Xác nhận hoàn tiền", "RF-" + code(id), order, body));
  }
}
