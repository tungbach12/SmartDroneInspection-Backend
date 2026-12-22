package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ContractStatementRendererTest {

  @Test
  void rendersConsolidatedDepositAndMultiFlightSettlementBreakdown() throws Exception {
    UUID requestId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID assetId = UUID.randomUUID();
    LocalDate date = LocalDate.of(2027, 4, 1);

    ServiceRequest request =
        new ServiceRequest(
            customerId,
            assetId,
            customerId,
            "Quarterly bridge audit",
            date,
            date.plusMonths(3),
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "MONTH",
            1,
            2,
            null,
            null);
    ReflectionTestUtils.setField(request, "id", requestId);
    request.markQuoted();
    BigDecimal contractTotal = new BigDecimal("20000000");
    ServiceRequestQuote quote =
        new ServiceRequestQuote(
            requestId,
            Instant.parse("2027-04-01T01:00:00Z"),
            Instant.parse("2027-04-01T03:00:00Z"),
            contractTotal,
            UUID.randomUUID());
    ReflectionTestUtils.setField(quote, "id", UUID.randomUUID());
    request.acceptQuote(quote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    request.initializeDepositTerms(new BigDecimal("30.00"), contractTotal);
    request.assignDepositSepayOrder(2027040101L);
    request.confirmOnlineDeposit("SEPAY-DEP-01", new BigDecimal("6000000"), "SEPAY");

    ServiceRequestOccurrence occ1 =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-04-01T01:00:00Z"),
            Instant.parse("2027-04-01T03:00:00Z"));
    ReflectionTestUtils.setField(occ1, "id", UUID.randomUUID());
    occ1.snapshotFinance(new BigDecimal("10000000"), new BigDecimal("15.00"));
    occ1.allocateDeposit(new BigDecimal("3000000"));
    occ1.acceptReport(UUID.randomUUID(), customerId);
    occ1.confirmOnlinePayment("SEPAY-SET-01", new BigDecimal("7000000"), "SEPAY");

    ServiceRequestOccurrence occ2 =
        new ServiceRequestOccurrence(
            requestId,
            2,
            Instant.parse("2027-05-01T01:00:00Z"),
            Instant.parse("2027-05-01T03:00:00Z"));
    ReflectionTestUtils.setField(occ2, "id", UUID.randomUUID());
    occ2.snapshotFinance(new BigDecimal("10000000"), new BigDecimal("15.00"));
    occ2.allocateDeposit(new BigDecimal("3000000"));
    occ2.acceptReport(UUID.randomUUID(), customerId);

    byte[] pdf =
        ContractStatementRenderer.render(
            request,
            List.of("Cầu Phú Mỹ (PM-01)"),
            "Công ty Hạ Tầng Demo",
            contractTotal,
            1,
            List.of(occ1, occ2),
            Map.of(occ1.getId(), "Cầu Phú Mỹ", occ2.getId(), "Cầu Phú Mỹ"));

    try (PDDocument document = PDDocument.load(pdf)) {
      String text = new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
      assertThat(text)
          .contains(
              "Contract billing statement",
              "20.000.000 VND",
              "6.000.000 VND",
              "13.000.000 VND",
              "7.000.000 VND",
              "#1 · Cầu Phú Mỹ",
              "#2 · Cầu Phú Mỹ",
              "PAID · Sepay (VietQR)",
              "PAYMENT_DUE",
              "SEPAY-SET-01",
              "Net paid after refunds 13.000.000 VND");
    }
  }
}
