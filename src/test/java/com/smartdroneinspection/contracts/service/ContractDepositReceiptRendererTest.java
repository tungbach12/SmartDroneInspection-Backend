package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ContractDepositReceiptRendererTest {

  @Test
  void rendersAllAssetsOneTimeMultiAssetScopeAndVietnameseCustomerName() throws Exception {
    ServiceRequest request =
        buildSettledRequest(
            RequestType.ONE_TIME,
            "3 buildings · Inspection",
            new BigDecimal("52500000"),
            new BigDecimal("15750000"));

    byte[] pdf =
        ContractDepositReceiptRenderer.render(
            request,
            List.of(
                "Commercial Mall B (MALL-B)",
                "High-Rise Office A (TOWER-A)",
                "Logistics Hub C (WAREHOUSE-C)"),
            "Công ty TNHH Hạ Tầng Demo",
            new BigDecimal("52500000"),
            3,
            3);

    try (PDDocument document = PDDocument.load(pdf)) {
      String text = new PDFTextStripper().getText(document);
      assertThat(text)
          .contains(
              "Assets (3)",
              "Commercial Mall B (MALL-B)",
              "High-Rise Office A (TOWER-A)",
              "Logistics Hub C (WAREHOUSE-C)",
              "Công ty TNHH Hạ Tầng Demo",
              "One-time (3 flights across 3 assets)",
              "52.500.000 VND",
              "15.750.000 VND")
          .doesNotContain("Recurring", "H# T#ng");
    }
  }

  @Test
  void rendersRecurringScopeLabelOnlyForRecurringContracts() throws Exception {
    ServiceRequest request =
        buildSettledRequest(
            RequestType.RECURRING,
            "Quarterly bridge audit",
            new BigDecimal("30000000"),
            new BigDecimal("9000000"));

    byte[] pdf =
        ContractDepositReceiptRenderer.render(
            request,
            List.of("East Bridge (BRG-01)"),
            "Công ty Cầu Đường Việt",
            new BigDecimal("30000000"),
            1,
            3);

    try (PDDocument document = PDDocument.load(pdf)) {
      String text = new PDFTextStripper().getText(document);
      assertThat(text)
          .contains(
              "Asset", "East Bridge (BRG-01)", "Công ty Cầu Đường Việt", "Recurring (3 flights)")
          .doesNotContain("Assets (");
    }
  }

  private static ServiceRequest buildSettledRequest(
      RequestType requestType,
      String description,
      BigDecimal contractTotal,
      BigDecimal depositPaid) {
    UUID requestId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID assetId = UUID.randomUUID();
    LocalDate date = LocalDate.of(2027, 3, 15);
    ServiceRequest request =
        new ServiceRequest(
            customerId,
            assetId,
            customerId,
            description,
            date,
            requestType == RequestType.RECURRING ? date.plusMonths(6) : date,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            requestType,
            requestType == RequestType.RECURRING ? "MONTH" : null,
            requestType == RequestType.RECURRING ? 1 : null,
            requestType == RequestType.RECURRING ? 3 : null,
            null,
            null);
    ReflectionTestUtils.setField(request, "id", requestId);
    request.markQuoted();
    ServiceRequestQuote quote =
        new ServiceRequestQuote(
            requestId,
            description,
            Instant.parse("2027-03-15T01:00:00Z"),
            Instant.parse("2027-03-15T03:00:00Z"),
            contractTotal,
            UUID.randomUUID());
    ReflectionTestUtils.setField(quote, "id", UUID.randomUUID());
    request.acceptQuote(quote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    request.initializeDepositTerms(new BigDecimal("30.00"), contractTotal);
    request.assignDepositSepayOrder(1659140205L);
    request.confirmOnlineDeposit("SEPAY-MOCK-1659140205", depositPaid, "SEPAY");
    return request;
  }
}
