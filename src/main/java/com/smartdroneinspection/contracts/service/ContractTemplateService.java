package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestQuoteResponse.QuoteLineItemResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestResponse;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequest.ServiceRequestStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.users.UserAccess;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ContractTemplateService {
  private static final String DOCX = DocxTemplateProcessor.CONTENT_TYPE;
  private final JdbcClient db;
  private final ContractWorkflowService workflow;
  private final UserAccess users;
  private final ServiceRequestOccurrenceRepository occurrences;
  private final Optional<EvidenceObjectStore> storage;
  private final DocxTemplateProcessor processor = new DocxTemplateProcessor();

  public ContractTemplateService(
      JdbcClient db,
      ContractWorkflowService workflow,
      UserAccess users,
      ServiceRequestOccurrenceRepository occurrences,
      Optional<EvidenceObjectStore> storage) {
    this.db = db;
    this.workflow = workflow;
    this.users = users;
    this.occurrences = occurrences;
    this.storage = storage;
  }

  public List<TemplateVersion> list(UUID actorId, RequestType type) {
    requireRole(actorId, Roles.ADMIN);
    return db
        .sql(
            """
        SELECT * FROM contract_template_versions
        WHERE contract_type = :type AND deleted_at IS NULL
        ORDER BY version_no DESC
        """)
        .param("type", type.name())
        .query(TemplateRow.class)
        .list()
        .stream()
        .map(TemplateRow::response)
        .toList();
  }

  @Transactional
  public TemplateVersion upload(
      UUID actorId,
      RequestType type,
      String title,
      String notes,
      boolean active,
      MultipartFile file) {
    requireRole(actorId, Roles.ADMIN);
    return saveTemplate(
        actorId, type, title, notes, active, file.getOriginalFilename(), extract(file));
  }

  @Transactional
  public TemplateVersion blank(
      UUID actorId, RequestType type, String title, String notes, boolean active) {
    requireRole(actorId, Roles.ADMIN);
    String name = title(title);
    return saveTemplate(
        actorId, type, name, notes, active, "template.docx", processor.createBlankDocx(name));
  }

  @Transactional
  public TemplateVersion activate(UUID actorId, UUID versionId) {
    requireRole(actorId, Roles.ADMIN);
    TemplateRow row = template(versionId);
    lockTemplateType(RequestType.valueOf(row.contractType()));
    TemplateRow current = template(versionId);
    activate(current.contractType(), versionId);
    return template(versionId).response();
  }

  @Transactional
  public void delete(UUID actorId, UUID versionId) {
    requireRole(actorId, Roles.ADMIN);
    TemplateRow row = template(versionId);
    lockTemplateType(RequestType.valueOf(row.contractType()));
    TemplateRow current = template(versionId);
    if (current.active()) {
      throw problem(
          HttpStatus.CONFLICT,
          "CONTRACT_TEMPLATE_ACTIVE",
          "Activate another version before deleting the active contract template");
    }
    db.sql(
            """
        UPDATE contract_template_versions
        SET deleted_at = :deletedAt,
            deleted_by_user_id = :actorId
        WHERE id = :id AND deleted_at IS NULL
        """)
        .param("deletedAt", OffsetDateTime.now(java.time.ZoneOffset.UTC))
        .param("actorId", actorId)
        .param("id", versionId)
        .update();
  }

  public DocumentFile templateFile(UUID actorId, UUID versionId) {
    requireRole(actorId, Roles.ADMIN, Roles.MANAGER);
    TemplateRow row = template(versionId);
    return open(row.fileName(), DOCX, row.sizeBytes(), row.objectKey());
  }

  @Transactional(readOnly = true)
  public RequestDocuments requestDocuments(UUID actorId, UUID requestId) {
    var actor = requireRole(actorId, Roles.ADMIN, Roles.MANAGER);
    ServiceRequest request = workflow.requireContractDocumentRequest(actorId, requestId, false);
    return new RequestDocuments(
        activeTemplate(request.getRequestType()).map(TemplateRow::response).orElse(null),
        latestDraft(requestId).map(DraftRow::response).orElse(null),
        actor.hasRole(Roles.MANAGER) && editable(request));
  }

  @Transactional
  public DraftVersion generate(UUID actorId, UUID requestId, UUID expectedDraftId) {
    ServiceRequest request = editableRequest(actorId, requestId);
    Optional<DraftRow> previous = verifyDraftVersion(requestId, expectedDraftId);
    TemplateRow template =
        activeTemplate(request.getRequestType())
            .orElseThrow(
                () ->
                    problem(
                        HttpStatus.CONFLICT,
                        "CONTRACT_TEMPLATE_INACTIVE",
                        "Activate a template for this contract type"));
    byte[] generated;
    try (InputStream content = store().open(template.objectKey())) {
      generated =
          processor.fillPlaceholders(
              content.readNBytes(DocxTemplateProcessor.MAX_SIZE + 1),
              placeholders(workflow.get(actorId, requestId)));
    } catch (IOException ex) {
      throw storageFailure();
    } catch (IllegalArgumentException ex) {
      throw invalidDocx();
    }
    return saveDraft(
        actorId, requestId, template.id(), previous, "contract-" + requestId + ".docx", generated);
  }

  @Transactional
  public DraftVersion uploadDraft(
      UUID actorId, UUID requestId, UUID expectedDraftId, MultipartFile file) {
    editableRequest(actorId, requestId);
    Optional<DraftRow> previous = verifyDraftVersion(requestId, expectedDraftId);
    DraftRow baseline =
        previous.orElseThrow(
            () ->
                problem(
                    HttpStatus.CONFLICT,
                    "CONTRACT_DRAFT_REQUIRED",
                    "Generate the first draft from an active template"));
    return saveDraft(
        actorId,
        requestId,
        baseline.templateVersionId(),
        previous,
        baseline.fileName(),
        extract(file));
  }

  @Transactional(readOnly = true)
  public DocumentFile draftFile(UUID actorId, UUID requestId) {
    requireRole(actorId, Roles.ADMIN, Roles.MANAGER, Roles.CUSTOMER);
    workflow.requireContractDocumentRequest(actorId, requestId, false);
    DraftRow row =
        latestDraft(requestId)
            .orElseThrow(
                () ->
                    problem(
                        HttpStatus.NOT_FOUND,
                        "CONTRACT_DRAFT_NOT_FOUND",
                        "No contract draft exists for this request"));
    return open(row.fileName(), DOCX, row.sizeBytes(), row.objectKey());
  }

  @Transactional(readOnly = true)
  public DocumentFile signedFile(UUID actorId, UUID requestId) {
    requireRole(actorId, Roles.ADMIN);
    ServiceRequest request = workflow.requireContractDocumentRequest(actorId, requestId, false);
    if (request.getContractObjectKey() == null) {
      throw problem(
          HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND", "No signed contract exists for this request");
    }
    return open(
        request.getContractFileName(),
        request.getContractContentType(),
        request.getContractSizeBytes(),
        request.getContractObjectKey());
  }

  @Transactional(readOnly = true)
  public HistoryPage history(UUID actorId, RequestType type, String query, int page, int size) {
    requireRole(actorId, Roles.ADMIN);
    int limit = Math.clamp(size, 1, 100);
    int offsetPage = Math.max(0, page);
    String search = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
    String requestIdSearch = search.startsWith("#") ? search.substring(1) : search;
    String searchTerms =
        """
        WITH name_search AS (
          SELECT to_tsquery('simple', string_agg(quote_literal(term) || ':*', ' & ')) AS prefixes
          FROM regexp_split_to_table(:search, '[^[:alnum:]]+') AS input(term)
          WHERE char_length(:search) > 1 AND term <> ''
        )
        """;
    String match =
        """
        FROM service_requests r
        JOIN users u ON u.id = r.owner_customer_id
        CROSS JOIN name_search
        LEFT JOIN service_request_deposits dep ON dep.request_id = r.id
        LEFT JOIN LATERAL (
          SELECT string_agg(a.name, ', ' ORDER BY ra.sort_order, a.id) AS names,
                 array_agg(a.name) AS name_candidates,
                 max(CASE
                   WHEN char_length(:search) < 2 THEN 0
                   WHEN lower(a.asset_code) = :search THEN 2
                   WHEN starts_with(lower(a.asset_code), :search) THEN 1
                   ELSE 0
                 END) AS code_rank
          FROM assets a
          LEFT JOIN service_request_assets ra ON ra.asset_id = a.id AND ra.request_id = r.id
          WHERE ra.request_id = r.id OR a.id = r.asset_id
        ) sites ON true
        CROSS JOIN LATERAL (
          SELECT greatest(sites.code_rank, CASE
            WHEN char_length(:requestIdSearch) < 2 THEN 0
            WHEN :requestIdSearch IN (r.id::text, left(r.id::text, 8)) THEN 2
            WHEN starts_with(r.id::text, :requestIdSearch) THEN 1
            ELSE 0
          END) AS rank
        ) code_match
        WHERE (r.contract_object_key IS NOT NULL OR r.contract_draft_object_key IS NOT NULL)
          AND (:type = '' OR r.request_type = :type)
          AND (
            :search = '' OR code_match.rank > 0 OR EXISTS (
              SELECT 1
              FROM unnest(array_append(sites.name_candidates, u.full_name)) AS candidate(name)
              WHERE CASE WHEN char_length(:search) = 1 THEN lower(btrim(candidate.name)) = :search
                         ELSE to_tsvector('simple', candidate.name) @@ name_search.prefixes
                    END
            )
          )
        """;
    String typeName = type == null ? "" : type.name();
    long count =
        db.sql(searchTerms + "SELECT count(*) " + match)
            .param("type", typeName)
            .param("search", search)
            .param("requestIdSearch", requestIdSearch)
            .query(Long.class)
            .single();
    var entries =
        db.sql(
                searchTerms
                    + """
        SELECT r.id AS request_id, r.request_type AS contract_type, u.full_name AS customer_name,
               sites.names AS asset_names, r.contract_draft_file_name AS draft_file_name,
               regexp_replace(r.contract_object_key, '^.*/', '') AS signed_file_name, dep.deposit_amount, dep.deposit_status,
               dep.deposit_reference, dep.deposit_confirmed_at,
               (SELECT sum(i.total_price)
                FROM service_request_occurrences o JOIN service_invoices i ON i.occurrence_id = o.id
                WHERE o.request_id = r.id AND o.status <> 'CANCELLED') AS invoice_total,
               (SELECT sum(p.refunded_amount)
                FROM service_request_occurrences o JOIN service_payments p ON p.occurrence_id = o.id
                WHERE o.request_id = r.id) AS refunded_total,
               (SELECT sum(p.final_payout_amount)
                FROM service_request_occurrences o JOIN inspector_payouts p ON p.occurrence_id = o.id
                WHERE o.request_id = r.id AND p.payout_status = 'PAID') AS payout_total
        """
                    + match
                    + """
        ORDER BY code_match.rank DESC,
                 greatest(r.contract_draft_updated_at, r.contract_uploaded_at) DESC, r.id
        LIMIT :limit OFFSET :offset
        """)
            .param("type", typeName)
            .param("search", search)
            .param("requestIdSearch", requestIdSearch)
            .param("limit", limit)
            .param("offset", (long) offsetPage * limit)
            .query(HistoryEntry.class)
            .list();
    return new HistoryPage(entries, count, offsetPage, limit);
  }

  private TemplateVersion saveTemplate(
      UUID actorId,
      RequestType type,
      String rawTitle,
      String notes,
      boolean active,
      String fileName,
      byte[] content) {
    String title = title(rawTitle);
    if (notes != null && notes.length() > 1000) {
      throw problem(
          HttpStatus.BAD_REQUEST,
          "VALIDATION_FAILED",
          "Template notes must be up to 1000 characters");
    }
    lockTemplateType(type);
    String typeName = type.name();
    int version =
        db.sql(
                """
        SELECT coalesce(max(version_no), 0) + 1 FROM contract_template_versions WHERE contract_type = :type
        """)
            .param("type", typeName)
            .query(Integer.class)
            .single();
    UUID id = UUID.randomUUID();
    String key = "contracts/templates/" + typeName + "/" + id + ".docx";
    persistObject(key, content);
    db.sql(
            """
        INSERT INTO contract_template_versions (id, contract_type, version_no, title, notes, file_name,
          content_type, size_bytes, object_key, created_by_user_id)
        VALUES (:id, :type, :version, :title, :notes, :name, :mime, :size, :key, :actor)
        """)
        .param("id", id)
        .param("type", typeName)
        .param("version", version)
        .param("title", title)
        .param("notes", notes)
        .param("name", normalizeFileName(fileName))
        .param("mime", DOCX)
        .param("size", content.length)
        .param("key", key)
        .param("actor", actorId)
        .update();
    if (active) {
      activate(typeName, id);
    }
    return template(id).response();
  }

  private void lockTemplateType(RequestType type) {
    db.sql("SELECT pg_advisory_xact_lock(891310, :type)")
        .param("type", type.ordinal())
        .query((rs, row) -> true)
        .single();
  }

  private void activate(String type, UUID id) {
    db.sql(
            "UPDATE contract_template_versions SET active = false WHERE contract_type = :type AND active")
        .param("type", type)
        .update();
    db.sql(
            "UPDATE contract_template_versions SET active = true WHERE id = :id AND deleted_at IS NULL")
        .param("id", id)
        .update();
  }

  private TemplateRow template(UUID id) {
    return db.sql("SELECT * FROM contract_template_versions WHERE id = :id AND deleted_at IS NULL")
        .param("id", id)
        .query(TemplateRow.class)
        .optional()
        .orElseThrow(
            () ->
                problem(
                    HttpStatus.NOT_FOUND,
                    "CONTRACT_TEMPLATE_NOT_FOUND",
                    "Template version was not found"));
  }

  private Optional<TemplateRow> activeTemplate(RequestType type) {
    return db.sql(
            """
        SELECT * FROM contract_template_versions
        WHERE contract_type = :type AND active AND deleted_at IS NULL
        """)
        .param("type", type.name())
        .query(TemplateRow.class)
        .optional();
  }

  private Optional<DraftRow> latestDraft(UUID requestId) {
    return db.sql(
            """
        SELECT d.* FROM service_requests r JOIN service_request_contract_drafts d
          ON d.id = r.contract_draft_version_id WHERE r.id = :id
        """)
        .param("id", requestId)
        .query(DraftRow.class)
        .optional();
  }

  private Optional<DraftRow> verifyDraftVersion(UUID requestId, UUID expectedDraftId) {
    Optional<DraftRow> previous = latestDraft(requestId);
    if (!java.util.Objects.equals(previous.map(DraftRow::id).orElse(null), expectedDraftId)) {
      throw problem(
          HttpStatus.CONFLICT, "CONTRACT_DRAFT_STALE", "The draft changed. Reload before saving");
    }
    return previous;
  }

  private DraftVersion saveDraft(
      UUID actorId,
      UUID requestId,
      UUID templateId,
      Optional<DraftRow> previous,
      String fileName,
      byte[] bytes) {
    UUID id = UUID.randomUUID();
    int version = previous.map(DraftRow::draftVersionNo).orElse(0) + 1;
    String key = "contracts/requests/" + requestId + "/drafts/" + id + ".docx";
    persistObject(key, bytes);
    OffsetDateTime createdAt = OffsetDateTime.now(java.time.ZoneOffset.UTC);
    db.sql(
            """
        INSERT INTO service_request_contract_drafts (id, service_request_id, template_version_id,
          draft_version_no, file_name, size_bytes, object_key, created_by_user_id, created_at)
        VALUES (:id, :request, :template, :version, :name, :size, :key, :actor, :created)
        """)
        .param("id", id)
        .param("request", requestId)
        .param("template", templateId)
        .param("version", version)
        .param("name", fileName)
        .param("size", bytes.length)
        .param("key", key)
        .param("actor", actorId)
        .param("created", createdAt)
        .update();
    db.sql(
            """
        UPDATE service_requests SET contract_template_version_id = :template, contract_draft_version_id = :id,
          contract_draft_file_name = :name, contract_draft_object_key = :key, contract_draft_updated_at = :created
        WHERE id = :request
        """)
        .param("id", id)
        .param("request", requestId)
        .param("template", templateId)
        .param("name", fileName)
        .param("key", key)
        .param("created", createdAt)
        .update();
    return new DraftVersion(id, templateId, version, fileName, bytes.length, actorId, createdAt);
  }

  private ServiceRequest editableRequest(UUID actorId, UUID requestId) {
    requireRole(actorId, Roles.MANAGER);
    ServiceRequest request = workflow.requireContractDocumentRequest(actorId, requestId, true);
    if (!editable(request)) {
      throw problem(
          HttpStatus.CONFLICT,
          "CONTRACT_DRAFT_LOCKED",
          "Drafts are editable after quote acceptance and before dispatch");
    }
    return request;
  }

  private boolean editable(ServiceRequest request) {
    if (request.getStatus() != ServiceRequestStatus.ACCEPTED
        && request.getStatus() != ServiceRequestStatus.CONTRACT_SIGNED) {
      return false;
    }
    return occurrences.findByRequestIdOrderByOccurrenceIndexAsc(request.getId()).stream()
        .noneMatch(
            item ->
                item.getInspectionId() != null
                    || item.getStatus() == ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);
  }

  static Map<String, String> placeholders(ServiceRequestResponse details) {
    var quote = details.currentQuote();
    Map<UUID, String> names =
        details.requestAssets().stream()
            .collect(
                Collectors.toMap(
                    ServiceRequestResponse.ServiceRequestAssetSummary::assetId,
                    asset -> text(asset.assetName()),
                    (first, duplicate) -> first));
    String addresses =
        details.requestAssets().stream()
            .map(asset -> text(asset.assetName()) + " — " + text(asset.assetLocationText()))
            .collect(Collectors.joining("\n"));
    if (addresses.isBlank()) {
      addresses = text(details.assetName()) + " — " + text(details.assetLocationText());
    }
    var lines = quote.lineItems();
    String items =
        lines.isEmpty()
            ? String.join("\n", details.inspectionItems())
            : lines.stream()
                .map(line -> formatInspectionLine(assetPrefix(names, line.assetId()), line))
                .collect(Collectors.joining("\n"));
    String price =
        lines.stream()
            .map(line -> formatLinePrice(assetPrefix(names, line.assetId()), line))
            .collect(Collectors.joining("\n"));
    BigDecimal total =
        "VND".equals(quote.currency()) ? quote.cycleTotalVnd() : quote.pricePerOccurrenceUsd();
    BigDecimal deposit = details.depositAmount();
    BigDecimal rate = details.depositRate() == null ? new BigDecimal("30") : details.depositRate();
    if (deposit == null && total != null) {
      deposit = total.multiply(rate).movePointLeft(2).setScale(2, java.math.RoundingMode.HALF_UP);
    }
    ZoneId zone = ZoneId.of(details.timezone());
    String first = window(quote.firstOccurrenceStartAt(), quote.firstOccurrenceEndAt(), zone);
    String schedule =
        details.occurrences().stream()
            .filter(item -> item.plannedStartAt() != null && item.plannedEndAt() != null)
            .map(item -> window(item.plannedStartAt(), item.plannedEndAt(), zone))
            .distinct()
            .collect(Collectors.joining("\n"));
    if (schedule.isEmpty()) {
      schedule = first;
    }
    if (details.requestType() == RequestType.RECURRING) {
      schedule +=
          "\n"
              + text(details.recurrenceUnit())
              + " × "
              + text(details.recurrenceInterval())
              + " · "
              + text(details.occurrenceCount())
              + " đợt · "
              + text(details.recurrenceEndDate());
    }
    return Map.ofEntries(
        Map.entry("customerName", text(details.ownerCustomerName())),
        Map.entry("customerEmail", text(details.ownerCustomerEmail())),
        Map.entry("customerPhone", text(details.ownerCustomerPhone())),
        Map.entry("assetsAddress", addresses),
        Map.entry("inspectionItems", items),
        Map.entry(
            "quoteBreakdown",
            (price.isEmpty() ? "" : price + "\n") + money(total, quote.currency())),
        Map.entry("depositAmount", money(deposit, quote.currency())),
        Map.entry("depositRate", rate.stripTrailingZeros().toPlainString() + "%"),
        Map.entry("firstOccurrence", first),
        Map.entry("recurrenceSchedule", schedule),
        Map.entry("requestId", details.id().toString()),
        Map.entry("scope", items.isBlank() ? text(details.description()) : items));
  }

  private static String assetPrefix(Map<UUID, String> names, UUID id) {
    return id != null && names.containsKey(id) ? names.get(id) + " — " : "";
  }

  static String formatInspectionLine(String prefix, QuoteLineItemResponse line) {
    if (line.minPhotos() <= 0 && line.minVideos() <= 0) {
      return prefix + line.itemLabel();
    }
    return prefix
        + line.itemLabel()
        + " (ảnh tối thiểu: "
        + line.minPhotos()
        + ", video tối thiểu: "
        + line.minVideos()
        + ")";
  }

  static String formatLinePrice(String prefix, QuoteLineItemResponse line) {
    if (line.quantity() <= 1) {
      BigDecimal amount = line.lineTotalVnd() != null ? line.lineTotalVnd() : line.unitPriceVnd();
      return prefix + line.itemLabel() + ": " + money(amount, "VND");
    }
    return prefix
        + line.itemLabel()
        + ": "
        + line.quantity()
        + " × "
        + money(line.unitPriceVnd(), "VND")
        + " = "
        + money(line.lineTotalVnd(), "VND");
  }

  private static String window(Instant start, Instant end, ZoneId zone) {
    DateTimeFormatter format = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(zone);
    return format.format(start) + " – " + format.format(end) + " (" + zone.getId() + ")";
  }

  private static String money(BigDecimal amount, String currency) {
    return amount == null ? "" : amount.stripTrailingZeros().toPlainString() + " " + currency;
  }

  private static String text(Object value) {
    return value == null ? "" : value.toString();
  }

  private static String title(String value) {
    if (value == null || value.isBlank() || value.strip().length() > 200) {
      throw problem(
          HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Template title must be 1–200 characters");
    }
    return value.strip();
  }

  private static String normalizeFileName(String name) {
    if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".docx")) {
      return "template.docx";
    }
    String clean = name.replaceAll("[\\\\/\\p{Cntrl}]", "_");
    return clean.length() <= 255 ? clean : clean.substring(0, 250) + ".docx";
  }

  private byte[] extract(MultipartFile file) {
    if (file.getSize() > DocxTemplateProcessor.MAX_SIZE) {
      throw invalidDocx();
    }
    try (InputStream stream = file.getInputStream()) {
      byte[] bytes = stream.readNBytes(DocxTemplateProcessor.MAX_SIZE + 1);
      return processor.prepareForEditing(bytes);
    } catch (IOException | IllegalArgumentException ex) {
      throw invalidDocx();
    }
  }

  private void persistObject(String key, byte[] file) {
    EvidenceObjectStore target = store();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (status == STATUS_ROLLED_BACK) {
              try {
                target.delete(key);
              } catch (IOException ex) {
                org.slf4j.LoggerFactory.getLogger(ContractTemplateService.class)
                    .warn("Failed to delete rolled back contract document {}", key, ex);
              }
            }
          }
        });
    try {
      target.put(key, DOCX, file.length, new ByteArrayInputStream(file));
    } catch (IOException ex) {
      throw storageFailure();
    }
  }

  private EvidenceObjectStore store() {
    return storage.orElseThrow(ContractTemplateService::storageFailure);
  }

  private DocumentFile open(String fileName, String type, Long size, String key) {
    try {
      return new DocumentFile(fileName, type, size, store().open(key));
    } catch (IOException ex) {
      throw storageFailure();
    }
  }

  private UserAccess.ActiveUser requireRole(UUID id, String... roles) {
    return users
        .findActiveUser(id)
        .filter(user -> java.util.Arrays.stream(roles).anyMatch(user::hasRole))
        .orElseThrow(() -> problem(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied"));
  }

  private static BusinessException invalidDocx() {
    return problem(
        HttpStatus.BAD_REQUEST, "INVALID_DOCX", "Expected a valid .docx document of up to 15 MB");
  }

  private static BusinessException storageFailure() {
    return problem(
        HttpStatus.BAD_GATEWAY, "STORAGE_FAILED", "Contract document storage is unavailable");
  }

  private static BusinessException problem(HttpStatus status, String code, String detail) {
    return new BusinessException(status, code, detail);
  }

  public record TemplateVersion(
      UUID id,
      String contractType,
      int versionNo,
      String title,
      String notes,
      String fileName,
      String contentType,
      long sizeBytes,
      boolean active,
      UUID createdByUserId,
      OffsetDateTime createdAt) {}

  public record DraftVersion(
      UUID id,
      UUID templateVersionId,
      int draftVersionNo,
      String fileName,
      long sizeBytes,
      UUID createdByUserId,
      OffsetDateTime createdAt) {}

  public record RequestDocuments(
      TemplateVersion activeTemplate, DraftVersion draft, boolean editable) {}

  public record DocumentFile(
      String fileName, String contentType, Long sizeBytes, InputStream stream) {}

  public record HistoryPage(List<HistoryEntry> items, long total, int page, int size) {}

  public record HistoryEntry(
      UUID requestId,
      String contractType,
      String customerName,
      String assetNames,
      String draftFileName,
      String signedFileName,
      BigDecimal depositAmount,
      String depositStatus,
      String depositReference,
      OffsetDateTime depositConfirmedAt,
      BigDecimal invoiceTotal,
      BigDecimal refundedTotal,
      BigDecimal payoutTotal) {

    @com.fasterxml.jackson.annotation.JsonProperty
    public String draftFileUrl() {
      return draftFileName == null
          ? null
          : "/api/v1/contracts/requests/" + requestId + "/contract-draft/file";
    }

    @com.fasterxml.jackson.annotation.JsonProperty
    public String signedFileUrl() {
      return signedFileName == null
          ? null
          : "/api/v1/admin/contracts/history/" + requestId + "/signed-file";
    }
  }

  record TemplateRow(
      UUID id,
      String contractType,
      int versionNo,
      String title,
      String notes,
      String fileName,
      String contentType,
      long sizeBytes,
      String objectKey,
      boolean active,
      UUID createdByUserId,
      OffsetDateTime createdAt) {
    TemplateVersion response() {
      return new TemplateVersion(
          id,
          contractType,
          versionNo,
          title,
          notes,
          fileName,
          contentType,
          sizeBytes,
          active,
          createdByUserId,
          createdAt);
    }
  }

  record DraftRow(
      UUID id,
      UUID serviceRequestId,
      UUID templateVersionId,
      int draftVersionNo,
      String fileName,
      long sizeBytes,
      String objectKey,
      UUID createdByUserId,
      OffsetDateTime createdAt) {
    DraftVersion response() {
      return new DraftVersion(
          id, templateVersionId, draftVersionNo, fileName, sizeBytes, createdByUserId, createdAt);
    }
  }
}
