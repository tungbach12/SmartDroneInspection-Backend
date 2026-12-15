package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetCategory;
import com.smartdroneinspection.assets.repository.AssetCategoryRepository;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestQuoteResponse.QuoteLineItemResponse;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuoteItem;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteItemRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ContractTemplateServiceTest {
  @Autowired ContractTemplateService service;
  @Autowired UserRepository users;
  @Autowired AssetRepository assets;
  @Autowired AssetCategoryRepository categories;
  @Autowired ServiceRequestRepository requests;
  @Autowired ServiceRequestQuoteRepository quotes;
  @Autowired ServiceRequestQuoteItemRepository quoteItems;
  @Autowired JdbcClient db;

  @Test
  void versionsAreIndependentPerTypeAndOnlyAdminCanChangeActiveVersion() throws Exception {
    UUID admin = user(UserRole.ADMIN);
    UUID manager = user(UserRole.MANAGER);
    UUID customer = user(UserRole.CUSTOMER);
    var oneTime = service.blank(admin, RequestType.ONE_TIME, "Hợp đồng một lần", null, true);
    var recurring = service.blank(admin, RequestType.RECURRING, "Hợp đồng định kỳ", null, true);
    byte[] original;
    try (var stream = service.templateFile(manager, oneTime.id()).stream()) {
      original = stream.readAllBytes();
    }
    new DocxTemplateProcessor().validateDocx(original);

    var next =
        service.upload(
            admin,
            RequestType.ONE_TIME,
            "Updated",
            "Revision",
            false,
            new MockMultipartFile(
                "file", "edited.docx", DocxTemplateProcessor.CONTENT_TYPE, original));
    assertThat(next.versionNo()).isEqualTo(oneTime.versionNo() + 1);
    assertThat(service.activate(admin, next.id()).active()).isTrue();
    assertThat(service.list(admin, RequestType.ONE_TIME))
        .filteredOn(version -> version.active())
        .extracting(version -> version.id())
        .containsExactly(next.id());
    assertThat(service.list(admin, RequestType.RECURRING))
        .filteredOn(version -> version.active())
        .extracting(version -> version.id())
        .containsExactly(recurring.id());
    assertThatThrownBy(() -> service.activate(manager, oneTime.id()))
        .isInstanceOfSatisfying(
            BusinessException.class, error -> assertThat(error.code()).isEqualTo("FORBIDDEN"));
    assertThatThrownBy(() -> service.templateFile(customer, next.id()))
        .isInstanceOfSatisfying(
            BusinessException.class, error -> assertThat(error.code()).isEqualTo("FORBIDDEN"));
    assertThat(
            service
                .history(admin, RequestType.ONE_TIME, UUID.randomUUID().toString(), 0, 20)
                .items())
        .isEmpty();
  }

  @Test
  void generatesThenVersionsDraftAndExposesOnlyScopedFileAccess() throws Exception {
    UUID admin = user(UserRole.ADMIN);
    UUID manager = user(UserRole.MANAGER);
    UUID customer = user(UserRole.CUSTOMER);
    var category =
        categories.saveAndFlush(
            new AssetCategory(
                "DOCX_" + UUID.randomUUID().toString().substring(0, 8), "Bridge", null, true));
    var asset =
        assets.saveAndFlush(
            new Asset(
                customer,
                category.getId(),
                "DOCX-" + UUID.randomUUID().toString().substring(0, 8),
                "Bridge at River A",
                "12 River Street",
                "{\"latitude\":10.7712,\"longitude\":106.7082}",
                null,
                null,
                null,
                List.of("Piers"),
                customer));
    LocalDate day = LocalDate.of(2027, 1, 13);
    var request =
        new ServiceRequest(
            customer,
            asset.getId(),
            customer,
            "Survey piers",
            day,
            day,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(16, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);
    request.reassignManager(manager, admin, Instant.now());
    request.markQuoted();
    UUID requestId = requests.saveAndFlush(request).getId();
    var quote =
        quotes.saveAndFlush(
            new ServiceRequestQuote(
                requestId,
                "Survey piers",
                Instant.parse("2027-01-13T02:00:00Z"),
                Instant.parse("2027-01-13T04:00:00Z"),
                new BigDecimal("1000000"),
                manager));
    quoteItems.saveAndFlush(
        new ServiceRequestQuoteItem(
            quote.getId(), asset.getId(), "Piers", new BigDecimal("1000000"), 1, 0, 4, 1));
    request.acceptQuote(quote, customer);
    requests.saveAndFlush(request);
    byte[] template =
        new DocxTemplateProcessor().createBlankDocx("{{customerName}} · {{inspectionItems}}");
    service.upload(
        admin,
        RequestType.ONE_TIME,
        "Bridge draft",
        null,
        true,
        new MockMultipartFile(
            "file", "template.docx", DocxTemplateProcessor.CONTENT_TYPE, template));

    var draft = service.generate(manager, requestId, null);
    byte[] file;
    try (var stream = service.draftFile(customer, requestId).stream()) {
      file = stream.readAllBytes();
    }
    try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(file))) {
      java.util.zip.ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null
          && !entry.getName().equals("word/document.xml")) {}
      assertThat(entry).isNotNull();
      assertThat(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
          .contains("CUSTOMER", "Piers", "ảnh tối thiểu: 4", "video tối thiểu: 1");
    }
    var next =
        service.uploadDraft(
            manager,
            requestId,
            draft.id(),
            new MockMultipartFile("file", "edited.docx", DocxTemplateProcessor.CONTENT_TYPE, file));
    assertThat(next.draftVersionNo()).isEqualTo(2);
    assertThat(next.templateVersionId()).isEqualTo(draft.templateVersionId());
    assertThat(service.requestDocuments(admin, requestId).draft().id()).isEqualTo(next.id());
    assertThat(service.history(admin, RequestType.ONE_TIME, "River A", 0, 20).items())
        .extracting(ContractTemplateService.HistoryEntry::requestId)
        .contains(requestId);
    assertThatThrownBy(() -> service.generate(manager, requestId, draft.id()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("CONTRACT_DRAFT_STALE"));
    assertThatThrownBy(() -> service.draftFile(user(UserRole.CUSTOMER), requestId))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("REQUEST_NOT_FOUND"));

    var assigned = requests.findById(requestId).orElseThrow();
    assigned.recordSignedContract("contracts/signed.pdf");
    assigned.markAssigned();
    requests.saveAndFlush(assigned);
    assertThatThrownBy(() -> service.generate(manager, requestId, next.id()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("CONTRACT_DRAFT_LOCKED"));
  }

  @Test
  void historyMatchesShortNamesExactlyAndPrioritizesCodesOverNamePrefixes() {
    UUID admin = user(UserRole.ADMIN);
    UUID customer = user(UserRole.CUSTOMER);
    UUID category =
        categories.saveAndFlush(new AssetCategory("HISTORY_SEARCH", "Bridge", null, true)).getId();
    UUID exactCode = requestWithDraft(customer, category, "QZX", "A");
    UUID prefixCode = requestWithDraft(customer, category, "QZX-ENDJ", "Alpha Bridge");
    String shortRequestId = exactCode.toString().substring(0, 8);
    UUID nameMatch =
        requestWithDraft(customer, category, "OTHER", "River Qzx Bridge " + shortRequestId);

    assertThat(historyIds(admin, " A ")).containsExactly(exactCode);
    assertThat(historyIds(admin, "j")).isEmpty();
    assertThat(historyIds(admin, "Bri Ri")).containsExactly(nameMatch);
    assertThat(historyIds(admin, "iver")).isEmpty();
    assertThat(historyIds(admin, "qZX")).containsExactly(exactCode, prefixCode, nameMatch);
    assertThat(historyIds(admin, shortRequestId)).containsExactly(exactCode, nameMatch);
    assertThat(historyIds(admin, "#" + shortRequestId)).startsWith(exactCode);
    assertThat(historyIds(admin, exactCode.toString())).containsExactly(exactCode);

    var secondPage = service.history(admin, RequestType.ONE_TIME, "qzx", 1, 1);
    assertThat(secondPage.total()).isEqualTo(3);
    assertThat(secondPage.items())
        .extracting(ContractTemplateService.HistoryEntry::requestId)
        .containsExactly(prefixCode);
  }

  private List<UUID> historyIds(UUID admin, String search) {
    return service.history(admin, RequestType.ONE_TIME, search, 0, 20).items().stream()
        .map(ContractTemplateService.HistoryEntry::requestId)
        .toList();
  }

  private UUID requestWithDraft(UUID customer, UUID category, String assetCode, String siteName) {
    UUID asset =
        assets
            .saveAndFlush(
                new Asset(
                    customer,
                    category,
                    assetCode,
                    siteName,
                    "12 River Street",
                    "{\"latitude\":10.7712,\"longitude\":106.7082}",
                    null,
                    null,
                    null,
                    List.of("Piers"),
                    customer))
            .getId();
    LocalDate day = LocalDate.of(2027, 1, 13);
    UUID request =
        requests
            .saveAndFlush(
                new ServiceRequest(
                    customer,
                    asset,
                    customer,
                    "Survey piers",
                    day,
                    day,
                    "Asia/Ho_Chi_Minh",
                    LocalTime.of(8, 0),
                    LocalTime.of(16, 0),
                    RequestType.ONE_TIME,
                    null,
                    null,
                    null,
                    null))
            .getId();
    db.sql(
            """
            UPDATE service_requests
            SET contract_draft_file_name = 'draft.docx',
                contract_draft_object_key = 'test/' || id || '/draft.docx',
                contract_draft_updated_at = now()
            WHERE id = :request
            """)
        .param("request", request)
        .update();
    return request;
  }

  @Test
  void formatsSimplifiedQuoteLinesCleanlyWithoutRedundantUnitOrZeroQuotas() {
    var simpleLine =
        new QuoteLineItemResponse(
            UUID.randomUUID(),
            null,
            "Mái tôn công nghiệp",
            new BigDecimal("2500000"),
            1,
            new BigDecimal("2500000"),
            0,
            0);
    var legacySizedLine =
        new QuoteLineItemResponse(
            UUID.randomUUID(),
            null,
            "Quét mặt dựng",
            new BigDecimal("10000"),
            450,
            new BigDecimal("4500000"),
            4,
            1);

    assertThat(ContractTemplateService.formatInspectionLine("", simpleLine))
        .isEqualTo("Mái tôn công nghiệp");
    assertThat(ContractTemplateService.formatLinePrice("", simpleLine))
        .isEqualTo("Mái tôn công nghiệp: 2500000 VND");

    assertThat(ContractTemplateService.formatInspectionLine("", legacySizedLine))
        .isEqualTo("Quét mặt dựng (ảnh tối thiểu: 4, video tối thiểu: 1)");
    assertThat(ContractTemplateService.formatLinePrice("", legacySizedLine))
        .isEqualTo("Quét mặt dựng: 450 × 10000 VND = 4500000 VND");
  }

  @Test
  void softDeletesInactiveTemplateVersionWhileProtectingActiveAndHistoricalReferences()
      throws Exception {
    UUID admin = user(UserRole.ADMIN);
    UUID manager = user(UserRole.MANAGER);
    byte[] docx = new DocxTemplateProcessor().createBlankDocx("Contract template");

    var activeVersion =
        service.upload(
            admin,
            RequestType.ONE_TIME,
            "Active v1",
            null,
            true,
            new MockMultipartFile("file", "v1.docx", DocxTemplateProcessor.CONTENT_TYPE, docx));
    var inactiveVersion =
        service.upload(
            admin,
            RequestType.ONE_TIME,
            "Draft v2",
            "Old note",
            false,
            new MockMultipartFile("file", "v2.docx", DocxTemplateProcessor.CONTENT_TYPE, docx));

    assertThatThrownBy(() -> service.delete(manager, inactiveVersion.id()))
        .isInstanceOfSatisfying(
            BusinessException.class, error -> assertThat(error.code()).isEqualTo("FORBIDDEN"));
    assertThatThrownBy(() -> service.delete(admin, activeVersion.id()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("CONTRACT_TEMPLATE_ACTIVE"));

    service.delete(admin, inactiveVersion.id());

    assertThat(service.list(admin, RequestType.ONE_TIME))
        .extracting(ContractTemplateService.TemplateVersion::id)
        .contains(activeVersion.id())
        .doesNotContain(inactiveVersion.id());
    assertThatThrownBy(() -> service.activate(admin, inactiveVersion.id()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("CONTRACT_TEMPLATE_NOT_FOUND"));
    assertThatThrownBy(() -> service.templateFile(admin, inactiveVersion.id()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("CONTRACT_TEMPLATE_NOT_FOUND"));

    var deletedMeta =
        db.sql(
                """
            SELECT deleted_at IS NOT NULL AS deleted, deleted_by_user_id
            FROM contract_template_versions
            WHERE id = :id
            """)
            .param("id", inactiveVersion.id())
            .query(
                (rs, rowNum) ->
                    Map.entry(
                        rs.getBoolean("deleted"), rs.getObject("deleted_by_user_id", UUID.class)))
            .single();
    assertThat(deletedMeta.getKey()).isTrue();
    assertThat(deletedMeta.getValue()).isEqualTo(admin);

    var nextVersion =
        service.upload(
            admin,
            RequestType.ONE_TIME,
            "Replacement v3",
            null,
            false,
            new MockMultipartFile("file", "v3.docx", DocxTemplateProcessor.CONTENT_TYPE, docx));
    assertThat(nextVersion.versionNo()).isEqualTo(inactiveVersion.versionNo() + 1);
  }

  private UUID user(UserRole role) {
    User user =
        new User(UUID.randomUUID() + "@templates.test", role.name(), null, UserStatus.ACTIVE);
    user.addRole(role);
    return users.saveAndFlush(user).getId();
  }
}
