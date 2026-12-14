package com.smartdroneinspection.contracts.api;

import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.service.ContractTemplateService;
import com.smartdroneinspection.contracts.service.ContractTemplateService.DocumentFile;
import com.smartdroneinspection.contracts.service.ContractTemplateService.DraftVersion;
import com.smartdroneinspection.contracts.service.ContractTemplateService.HistoryPage;
import com.smartdroneinspection.contracts.service.ContractTemplateService.RequestDocuments;
import com.smartdroneinspection.contracts.service.ContractTemplateService.TemplateVersion;
import com.smartdroneinspection.shared.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class ContractDocumentController {
  private final ContractTemplateService documents;

  public ContractDocumentController(ContractTemplateService documents) {
    this.documents = documents;
  }

  @GetMapping("/admin/contract-templates")
  public ApiResponse<List<TemplateVersion>> templates(
      @AuthenticationPrincipal Jwt jwt, @RequestParam RequestType contractType) {
    return ApiResponse.success(documents.list(actor(jwt), contractType));
  }

  @PostMapping(
      path = "/admin/contract-templates/upload",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ApiResponse<TemplateVersion> upload(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam RequestType contractType,
      @RequestParam String title,
      @RequestParam(required = false) String notes,
      @RequestParam(defaultValue = "false") boolean activate,
      @RequestPart MultipartFile file) {
    return ApiResponse.success(
        documents.upload(actor(jwt), contractType, title, notes, activate, file));
  }

  @PostMapping("/admin/contract-templates/blank")
  public ApiResponse<TemplateVersion> blank(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BlankTemplate input) {
    return ApiResponse.success(
        documents.blank(
            actor(jwt), input.contractType(), input.title(), input.notes(), input.activate()));
  }

  @PostMapping("/admin/contract-templates/versions/{versionId}/activate")
  public ApiResponse<TemplateVersion> activate(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID versionId) {
    return ApiResponse.success(documents.activate(actor(jwt), versionId));
  }

  @DeleteMapping("/admin/contract-templates/versions/{versionId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID versionId) {
    documents.delete(actor(jwt), versionId);
  }

  @GetMapping("/contracts/templates/versions/{versionId}/file")
  public ResponseEntity<InputStreamResource> templateFile(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID versionId) {
    return download(documents.templateFile(actor(jwt), versionId));
  }

  @GetMapping("/contracts/requests/{requestId}/active-template")
  public ApiResponse<RequestDocuments> activeTemplate(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(documents.requestDocuments(actor(jwt), requestId));
  }

  @PostMapping("/contracts/requests/{requestId}/contract-draft/generate")
  public ApiResponse<DraftVersion> generate(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @RequestParam(required = false) UUID expectedDraftId) {
    return ApiResponse.success(documents.generate(actor(jwt), requestId, expectedDraftId));
  }

  @PostMapping(
      path = "/contracts/requests/{requestId}/contract-draft/upload",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ApiResponse<DraftVersion> uploadDraft(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @RequestParam(required = false) UUID expectedDraftId,
      @RequestPart MultipartFile file) {
    return ApiResponse.success(documents.uploadDraft(actor(jwt), requestId, expectedDraftId, file));
  }

  @GetMapping("/contracts/requests/{requestId}/contract-draft/file")
  public ResponseEntity<InputStreamResource> draft(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return download(documents.draftFile(actor(jwt), requestId));
  }

  @GetMapping("/admin/contracts/history")
  public ApiResponse<HistoryPage> history(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(required = false) RequestType contractType,
      @RequestParam(required = false) String search,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.success(documents.history(actor(jwt), contractType, search, page, size));
  }

  @GetMapping("/admin/contracts/history/{requestId}/signed-file")
  public ResponseEntity<InputStreamResource> signedFile(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return download(documents.signedFile(actor(jwt), requestId));
  }

  private static ResponseEntity<InputStreamResource> download(DocumentFile file) {
    var response =
        ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(file.contentType()))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment()
                    .filename(file.fileName(), StandardCharsets.UTF_8)
                    .build()
                    .toString())
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store");
    if (file.sizeBytes() != null) {
      response.contentLength(file.sizeBytes());
    }
    return response.body(new InputStreamResource(file.stream()));
  }

  private static UUID actor(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }

  public record BlankTemplate(
      @NotNull RequestType contractType,
      @NotBlank @Size(max = 200) String title,
      @Size(max = 1000) String notes,
      boolean activate) {}
}
