package com.smartdroneinspection.contracts.api;

import com.smartdroneinspection.contracts.api.dto.request.AcceptServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.request.AssignOccurrenceRequest;
import com.smartdroneinspection.contracts.api.dto.request.AssignServiceRequestManagerRequest;
import com.smartdroneinspection.contracts.api.dto.request.CancelOccurrenceRefundRequest;
import com.smartdroneinspection.contracts.api.dto.request.CancelServiceRequestRequest;
import com.smartdroneinspection.contracts.api.dto.request.CollectionPlanRequest;
import com.smartdroneinspection.contracts.api.dto.request.CompleteOccurrenceRefundRequest;
import com.smartdroneinspection.contracts.api.dto.request.ConfirmOccurrencePaymentRequest;
import com.smartdroneinspection.contracts.api.dto.request.CreateServiceRequest;
import com.smartdroneinspection.contracts.api.dto.request.EvaluatePartnerCandidatesRequest;
import com.smartdroneinspection.contracts.api.dto.request.IssueServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.request.ReconcileRefundAllocationRequest;
import com.smartdroneinspection.contracts.api.dto.request.RecordInspectorPayoutAdvanceRequest;
import com.smartdroneinspection.contracts.api.dto.request.RecordInspectorReceivableRecoveryRequest;
import com.smartdroneinspection.contracts.api.dto.request.RecordOccurrencePayoutRequest;
import com.smartdroneinspection.contracts.api.dto.request.UpdateServiceRequestInspectionItemsRequest;
import com.smartdroneinspection.contracts.api.dto.response.AdminInvoiceResponse;
import com.smartdroneinspection.contracts.api.dto.response.CollectionResponse;
import com.smartdroneinspection.contracts.api.dto.response.ContractDepositPolicyResponse;
import com.smartdroneinspection.contracts.api.dto.response.FinanceHistoryPageResponse;
import com.smartdroneinspection.contracts.api.dto.response.ManagerFinanceHistoryResponse;
import com.smartdroneinspection.contracts.api.dto.response.OccurrenceFinanceResponse;
import com.smartdroneinspection.contracts.api.dto.response.PartnerCandidatePageResponse;
import com.smartdroneinspection.contracts.api.dto.response.PartnerCandidateResponse;
import com.smartdroneinspection.contracts.api.dto.response.SepayPaymentLinkResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestResponse;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestSchedulingPolicyResponse;
import com.smartdroneinspection.contracts.api.dto.response.VnPayPaymentLinkResponse;
import com.smartdroneinspection.contracts.service.ContractWorkflowService;
import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.users.UserAccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.math.BigDecimal;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/contracts/requests")
public class ContractWorkflowController {

  private final ContractWorkflowService workflow;

  public ContractWorkflowController(ContractWorkflowService workflow) {
    this.workflow = workflow;
  }

  @GetMapping("/managers")
  public ApiResponse<List<UserAccess.ServiceManagerContact>> listActiveServiceManagers(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(workflow.listActiveServiceManagers(actorId(jwt)));
  }

  @GetMapping("/partner-capabilities")
  public ApiResponse<
          List<
              com.smartdroneinspection.contracts.service.PartnerRegistryService.DroneFeatureOption>>
      listPartnerCapabilities(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(workflow.listPartnerCapabilities(actorId(jwt)));
  }

  @GetMapping("/scheduling-policy")
  public ApiResponse<ServiceRequestSchedulingPolicyResponse> getSchedulingPolicy(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(workflow.getSchedulingPolicy(actorId(jwt)));
  }

  @GetMapping("/deposit-policy")
  public ApiResponse<ContractDepositPolicyResponse> getDepositPolicy(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(workflow.getDepositPolicy(actorId(jwt)));
  }

  @GetMapping
  public ApiResponse<List<ServiceRequestResponse>> list(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(workflow.list(actorId(jwt)));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<ServiceRequestResponse> create(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateServiceRequest request) {
    return ApiResponse.success(workflow.create(actorId(jwt), request));
  }

  @PostMapping("/{requestId}/claim")
  public ApiResponse<ServiceRequestResponse> claimRequest(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(workflow.claimRequest(actorId(jwt), requestId));
  }

  @PutMapping("/{requestId}/manager-assignment")
  public ApiResponse<ServiceRequestResponse> reassignRequest(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @Valid @RequestBody AssignServiceRequestManagerRequest request) {
    return ApiResponse.success(
        workflow.reassignRequest(actorId(jwt), requestId, request.managerId()));
  }

  @DeleteMapping("/{requestId}/manager-assignment")
  public ApiResponse<ServiceRequestResponse> unassignRequest(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(workflow.unassignRequest(actorId(jwt), requestId));
  }

  @GetMapping("/{requestId}")
  public ApiResponse<ServiceRequestResponse> get(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(workflow.get(actorId(jwt), requestId));
  }

  @PostMapping(path = "/{requestId}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ApiResponse<ServiceRequestResponse> postMessage(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @RequestParam(required = false) String body,
      @RequestPart(name = "files", required = false) List<MultipartFile> files) {
    return ApiResponse.success(workflow.postMessage(actorId(jwt), requestId, body, files));
  }

  @GetMapping("/{requestId}/messages/{messageId}/attachments/{attachmentId}")
  public ResponseEntity<InputStreamResource> downloadMessageAttachment(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID messageId,
      @PathVariable UUID attachmentId) {
    ContractWorkflowService.MessageAttachmentFile file =
        workflow.openMessageAttachment(actorId(jwt), requestId, messageId, attachmentId);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(file.contentType()))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            (file.contentType().startsWith("image/")
                    ? ContentDisposition.inline()
                    : ContentDisposition.attachment())
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build()
                .toString())
        .contentLength(file.sizeBytes())
        .body(new InputStreamResource(file.stream()));
  }

  @PostMapping("/{requestId}/messages/read")
  public ApiResponse<ServiceRequestResponse> markMessagesRead(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(workflow.markMessagesRead(actorId(jwt), requestId));
  }

  @PostMapping("/{requestId}/partner-candidates")
  public ApiResponse<List<PartnerCandidateResponse>> evaluatePartnerCandidates(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @Valid @RequestBody EvaluatePartnerCandidatesRequest request) {
    return ApiResponse.success(
        workflow.evaluatePartnerCandidates(actorId(jwt), requestId, request));
  }

  @PostMapping("/{requestId}/partner-candidates/paged")
  public ApiResponse<PartnerCandidatePageResponse> evaluatePartnerCandidatesPaged(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @Valid @RequestBody EvaluatePartnerCandidatesRequest request,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "6") int pageSize,
      @RequestParam(required = false) String search,
      @RequestParam(defaultValue = "ELIGIBLE_ONLY") String eligibility,
      @RequestParam(defaultValue = "ALL") String altitude,
      @RequestParam(required = false) BigDecimal minimumCeilingMeters,
      @RequestParam(required = false) String capabilityCode) {
    return ApiResponse.success(
        workflow.evaluatePartnerCandidatesPaged(
            actorId(jwt),
            requestId,
            request,
            page,
            pageSize,
            search,
            eligibility,
            altitude,
            minimumCeilingMeters,
            capabilityCode));
  }

  @PutMapping("/{requestId}/inspection-items")
  public ApiResponse<ServiceRequestResponse> updateInspectionItems(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @Valid @RequestBody UpdateServiceRequestInspectionItemsRequest request) {
    return ApiResponse.success(
        workflow.updateInspectionItems(actorId(jwt), requestId, request.inspectionItems()));
  }

  @PutMapping("/{requestId}/quote")
  public ApiResponse<ServiceRequestResponse> saveQuote(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @Valid @RequestBody IssueServiceQuoteRequest request) {
    return ApiResponse.success(workflow.saveQuote(actorId(jwt), requestId, request));
  }

  @PostMapping("/{requestId}/quotes")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<ServiceRequestResponse> issueQuote(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @Valid @RequestBody IssueServiceQuoteRequest request) {
    return ApiResponse.success(workflow.saveQuote(actorId(jwt), requestId, request));
  }

  @PostMapping("/{requestId}/accept")
  public ApiResponse<ServiceRequestResponse> acceptQuote(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @RequestBody(required = false) AcceptServiceQuoteRequest request) {
    return ApiResponse.success(workflow.acceptQuote(actorId(jwt), requestId, request));
  }

  /**
   * @deprecated Legacy parent request contract upload: attaches to request and occurrence 1 for
   *     ONE_TIME. Prefer occurrence-level {@code
   *     /{requestId}/occurrences/{occurrenceId}/signed-contract}.
   */
  @Deprecated(since = "v1.1", forRemoval = false)
  @PostMapping("/{requestId}/signed-contract")
  public ApiResponse<ServiceRequestResponse> uploadSignedContract(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @RequestParam("file") MultipartFile file) {
    return ApiResponse.success(workflow.uploadSignedContract(actorId(jwt), requestId, file));
  }

  /**
   * @deprecated Legacy parent request contract download. Prefer occurrence-level {@code
   *     /{requestId}/occurrences/{occurrenceId}/contract-document}.
   */
  @Deprecated(since = "v1.1", forRemoval = false)
  @GetMapping("/{requestId}/signed-contract")
  public ResponseEntity<InputStreamResource> downloadSignedContract(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    ContractWorkflowService.SignedContractFile file =
        workflow.openSignedContract(actorId(jwt), requestId);
    ResponseEntity.BodyBuilder builder =
        ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(file.contentType()))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(file.fileName()).build().toString());
    if (file.sizeBytes() != null) {
      builder.contentLength(file.sizeBytes());
    }
    return builder.body(new InputStreamResource(file.stream()));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/signed-contract")
  public ApiResponse<ServiceRequestResponse> uploadOccurrenceSignedContract(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @RequestParam("file") MultipartFile file) {
    return ApiResponse.success(
        workflow.uploadOccurrenceSignedContract(actorId(jwt), requestId, occurrenceId, file));
  }

  @GetMapping("/{requestId}/occurrences/{occurrenceId}/contract-document")
  public ResponseEntity<InputStreamResource> downloadOccurrenceContract(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId)
      throws IOException {
    ContractWorkflowService.DownloadedContract document =
        workflow.openOccurrenceSignedContract(actorId(jwt), requestId, occurrenceId);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(document.contentType()))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(document.fileName(), StandardCharsets.UTF_8)
                .build()
                .toString())
        .body(new InputStreamResource(document.stream()));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/assign")
  public ApiResponse<ServiceRequestResponse> assignOccurrence(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @Valid @RequestBody AssignOccurrenceRequest request) {
    return ApiResponse.success(
        workflow.assignOccurrence(actorId(jwt), requestId, occurrenceId, request));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/unassign")
  public ApiResponse<ServiceRequestResponse> unassignOccurrence(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId) {
    return ApiResponse.success(workflow.unassignOccurrence(actorId(jwt), requestId, occurrenceId));
  }

  @PostMapping("/{requestId}/cancel")
  public ApiResponse<ServiceRequestResponse> cancelRequest(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @Valid @RequestBody(required = false) CancelServiceRequestRequest request) {
    return ApiResponse.success(
        workflow.cancelRequest(actorId(jwt), requestId, request != null ? request.reason() : null));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/cancel")
  public ApiResponse<ServiceRequestResponse> cancelOccurrence(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @Valid @RequestBody(required = false) CancelServiceRequestRequest request) {
    return ApiResponse.success(
        workflow.cancelOccurrence(
            actorId(jwt), requestId, occurrenceId, request != null ? request.reason() : null));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/accept-report")
  public ApiResponse<ServiceRequestResponse> customerAcceptReport(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @RequestParam UUID reportVersionId) {
    return ApiResponse.success(
        workflow.customerAcceptReport(actorId(jwt), requestId, occurrenceId, reportVersionId));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/confirm-payment")
  public ApiResponse<ServiceRequestResponse> confirmOccurrencePayment(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @Valid @RequestBody ConfirmOccurrencePaymentRequest request) {
    return ApiResponse.success(
        workflow.confirmOccurrencePayment(actorId(jwt), requestId, occurrenceId, request));
  }

  @GetMapping("/refund-window")
  public ApiResponse<Integer> refundWindow(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(workflow.refundWindow(actorId(jwt), null));
  }

  @PostMapping("/refund-window")
  public ApiResponse<Integer> updateRefundWindow(
      @AuthenticationPrincipal Jwt jwt, @RequestParam int days) {
    return ApiResponse.success(workflow.refundWindow(actorId(jwt), days));
  }

  @GetMapping("/{requestId}/occurrences/{occurrenceId}/refunds")
  public ApiResponse<ContractWorkflowService.RefundReview> refundReview(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId) {
    return ApiResponse.success(workflow.refundReview(actorId(jwt), requestId, occurrenceId));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/refunds/request")
  public ApiResponse<UUID> requestFullRefund(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @RequestParam String reason,
      @RequestPart(name = "files", required = false) List<MultipartFile> files) {
    return ApiResponse.success(
        workflow.requestFullRefund(actorId(jwt), requestId, occurrenceId, reason, files));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/refunds/{refundId}/approve")
  public ApiResponse<UUID> approveRefund(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @PathVariable UUID refundId) {
    return ApiResponse.success(
        workflow.approveRefund(actorId(jwt), requestId, occurrenceId, refundId));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/refunds/{refundId}/complete")
  public ApiResponse<ServiceRequestResponse> completeOccurrenceRefund(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @PathVariable UUID refundId,
      @Valid @RequestBody CompleteOccurrenceRefundRequest request) {
    return ApiResponse.success(
        workflow.completeOccurrenceRefund(
            actorId(jwt), requestId, occurrenceId, refundId, request));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/refunds/{refundId}/cancel")
  public ApiResponse<ServiceRequestResponse> cancelOccurrenceRefund(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @PathVariable UUID refundId,
      @Valid @RequestBody CancelOccurrenceRefundRequest request) {
    return ApiResponse.success(
        workflow.cancelOccurrenceRefund(actorId(jwt), requestId, occurrenceId, refundId, request));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/refunds/{refundId}/reconcile-allocation")
  public ApiResponse<ServiceRequestResponse> reconcileRefundAllocation(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @PathVariable UUID refundId,
      @Valid @RequestBody ReconcileRefundAllocationRequest request) {
    return ApiResponse.success(
        workflow.reconcileRefundAllocation(
            actorId(jwt), requestId, occurrenceId, refundId, request));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/receivables/{receivableId}/recover")
  public ApiResponse<ServiceRequestResponse> recordReceivableRecovery(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @PathVariable UUID receivableId,
      @Valid @RequestBody RecordInspectorReceivableRecoveryRequest request) {
    return ApiResponse.success(
        workflow.recordInspectorReceivableRecovery(
            actorId(jwt), requestId, occurrenceId, receivableId, request));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/cancel-unpaid-order")
  public ApiResponse<ServiceRequestResponse> cancelUnpaidPaymentOrder(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId) {
    return ApiResponse.success(
        workflow.cancelUnpaidPaymentOrder(actorId(jwt), requestId, occurrenceId));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/payout-advance")
  public ApiResponse<OccurrenceFinanceResponse> recordOccurrencePayoutAdvance(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @Valid @RequestBody RecordInspectorPayoutAdvanceRequest request) {
    return ApiResponse.success(
        workflow.recordOccurrencePayoutAdvance(actorId(jwt), requestId, occurrenceId, request));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/record-payout")
  public ApiResponse<ServiceRequestResponse> recordOccurrencePayout(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @Valid @RequestBody RecordOccurrencePayoutRequest request) {
    return ApiResponse.success(
        workflow.recordPayoutFromWeb(actorId(jwt), requestId, occurrenceId, request));
  }

  public ApiResponse<FinanceHistoryPageResponse> customerFinanceHistory(
      Jwt jwt, int page, int size) {
    return ApiResponse.success(workflow.customerFinanceHistory(actorId(jwt), page, size));
  }

  @GetMapping("/finance-history/customer")
  public ApiResponse<FinanceHistoryPageResponse> customerFinanceHistory(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String kind,
      @RequestParam(required = false) String method,
      @RequestParam(required = false) String search,
      @RequestParam(required = false)
          @org.springframework.format.annotation.DateTimeFormat(
              iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
          java.time.LocalDate from,
      @RequestParam(required = false)
          @org.springframework.format.annotation.DateTimeFormat(
              iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
          java.time.LocalDate to) {
    if (isBlank(status)
        && isBlank(kind)
        && isBlank(method)
        && isBlank(search)
        && from == null
        && to == null) {
      return customerFinanceHistory(jwt, page, size);
    }
    return ApiResponse.success(
        workflow.customerFinanceHistory(
            actorId(jwt), page, size, status, kind, method, search, from, to));
  }

  public ApiResponse<FinanceHistoryPageResponse> inspectorFinanceHistory(
      Jwt jwt, int page, int size) {
    return ApiResponse.success(workflow.inspectorFinanceHistory(actorId(jwt), page, size));
  }

  @GetMapping("/finance-history/inspector")
  public ApiResponse<FinanceHistoryPageResponse> inspectorFinanceHistory(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String kind,
      @RequestParam(required = false) String method,
      @RequestParam(required = false) String search,
      @RequestParam(required = false)
          @org.springframework.format.annotation.DateTimeFormat(
              iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
          java.time.LocalDate from,
      @RequestParam(required = false)
          @org.springframework.format.annotation.DateTimeFormat(
              iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
          java.time.LocalDate to) {
    if (isBlank(status)
        && isBlank(kind)
        && isBlank(method)
        && isBlank(search)
        && from == null
        && to == null) {
      return inspectorFinanceHistory(jwt, page, size);
    }
    return ApiResponse.success(
        workflow.inspectorFinanceHistory(
            actorId(jwt), page, size, status, kind, method, search, from, to));
  }

  @GetMapping("/finance-history/customer/{occurrenceId}")
  public ApiResponse<OccurrenceFinanceResponse> customerFinanceHistoryDetail(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID occurrenceId) {
    return ApiResponse.success(workflow.customerFinanceHistoryDetail(actorId(jwt), occurrenceId));
  }

  @GetMapping("/finance-history/inspector/{occurrenceId}")
  public ApiResponse<OccurrenceFinanceResponse> inspectorFinanceHistoryDetail(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID occurrenceId) {
    return ApiResponse.success(workflow.inspectorFinanceHistoryDetail(actorId(jwt), occurrenceId));
  }

  public ApiResponse<ManagerFinanceHistoryResponse> managerFinanceHistory(
      Jwt jwt, int page, int size, String scope) {
    if ("PAYOUTS".equalsIgnoreCase(scope) || "REVENUE".equalsIgnoreCase(scope)) {
      return ApiResponse.success(workflow.managerFinanceHistory(actorId(jwt), page, size, scope));
    }
    return ApiResponse.success(workflow.managerFinanceHistory(actorId(jwt), page, size));
  }

  @GetMapping("/finance-history/ledger")
  public ApiResponse<com.smartdroneinspection.contracts.api.dto.response.CashLedgerResponse>
      cashLedger(
          @AuthenticationPrincipal Jwt jwt,
          @RequestParam(defaultValue = "0") int page,
          @RequestParam(defaultValue = "20") int size,
          @RequestParam java.util.Map<String, String> filters) {
    return ApiResponse.success(workflow.cashLedger(actorId(jwt), page, size, filters));
  }

  @GetMapping("/finance-history/manager")
  public ApiResponse<ManagerFinanceHistoryResponse> managerFinanceHistory(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(defaultValue = "ALL") String scope,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String kind,
      @RequestParam(required = false) String method,
      @RequestParam(required = false) String search,
      @RequestParam(required = false)
          @org.springframework.format.annotation.DateTimeFormat(
              iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
          java.time.LocalDate from,
      @RequestParam(required = false)
          @org.springframework.format.annotation.DateTimeFormat(
              iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
          java.time.LocalDate to) {
    if (isBlank(status)
        && isBlank(kind)
        && isBlank(method)
        && isBlank(search)
        && from == null
        && to == null) {
      return managerFinanceHistory(jwt, page, size, scope);
    }
    return ApiResponse.success(
        workflow.managerFinanceHistory(
            actorId(jwt), page, size, scope, status, kind, method, search, from, to));
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  @GetMapping("/finance-history/admin/invoices")
  public ApiResponse<List<AdminInvoiceResponse>> adminInvoices(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(workflow.adminInvoices(actorId(jwt)));
  }

  @GetMapping("/finance-history/manager/{occurrenceId}")
  public ApiResponse<OccurrenceFinanceResponse> managerFinanceHistoryDetail(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID occurrenceId) {
    return ApiResponse.success(workflow.managerFinanceHistoryDetail(actorId(jwt), occurrenceId));
  }

  @GetMapping("/{requestId}/occurrences/{occurrenceId}/collection")
  public ApiResponse<CollectionResponse> collection(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId) {
    return ApiResponse.success(workflow.collection(actorId(jwt), requestId, occurrenceId, null));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/collection")
  public ApiResponse<CollectionResponse> recordCollectionPlan(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      @Valid @RequestBody CollectionPlanRequest input) {
    return ApiResponse.success(workflow.collection(actorId(jwt), requestId, occurrenceId, input));
  }

  @GetMapping("/{requestId}/occurrences/{occurrenceId}/finance")
  public ApiResponse<OccurrenceFinanceResponse> getOccurrenceFinance(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId) {
    return ApiResponse.success(
        workflow.getOccurrenceFinance(actorId(jwt), requestId, occurrenceId));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/sepay/create-payment-link")
  public ApiResponse<SepayPaymentLinkResponse> createSepayPaymentLink(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId) {
    return ApiResponse.success(
        workflow.createSepayPaymentLink(actorId(jwt), requestId, occurrenceId));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/sepay/create-payout-link")
  public ApiResponse<SepayPaymentLinkResponse> createSepayPayoutLink(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId) {
    return ApiResponse.success(
        workflow.createSepayPayoutLink(actorId(jwt), requestId, occurrenceId));
  }

  @PostMapping("/{requestId}/occurrences/{occurrenceId}/vnpay/create-payment-url")
  public ApiResponse<VnPayPaymentLinkResponse> createVnPayPaymentUrl(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @PathVariable UUID occurrenceId,
      HttpServletRequest httpRequest) {
    String clientIp = extractClientIp(httpRequest);
    return ApiResponse.success(
        workflow.createVnPayPaymentLink(actorId(jwt), requestId, occurrenceId, clientIp));
  }

  @PostMapping("/{requestId}/deposit/sepay-link")
  public ApiResponse<SepayPaymentLinkResponse> createDepositSepayLink(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(workflow.createDepositSepayLink(actorId(jwt), requestId));
  }

  @PostMapping("/{requestId}/deposit/sepay/mock-pay")
  public ApiResponse<ServiceRequestResponse> mockConfirmDepositSepayPayment(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(workflow.mockConfirmDepositSepayPayment(actorId(jwt), requestId));
  }

  @PostMapping("/{requestId}/deposit/vnpay-url")
  public ApiResponse<VnPayPaymentLinkResponse> createDepositVnPayUrl(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID requestId,
      @RequestParam(defaultValue = "false") boolean mobileClient,
      HttpServletRequest httpRequest) {
    String clientIp = extractClientIp(httpRequest);
    return ApiResponse.success(
        workflow.createDepositVnPayLink(actorId(jwt), requestId, clientIp, mobileClient));
  }

  @PostMapping("/{requestId}/deposit/cancel-order")
  public ApiResponse<ServiceRequestResponse> cancelUnpaidDepositOrder(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return ApiResponse.success(workflow.cancelUnpaidDepositOrder(actorId(jwt), requestId));
  }

  @GetMapping("/{requestId}/deposit/receipt")
  public ResponseEntity<InputStreamResource> downloadDepositReceipt(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return toAttachmentResponse(workflow.openDepositReceipt(actorId(jwt), requestId));
  }

  @GetMapping("/{requestId}/statement-document")
  public ResponseEntity<InputStreamResource> downloadContractStatement(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID requestId) {
    return toAttachmentResponse(workflow.openContractStatement(actorId(jwt), requestId));
  }

  private static ResponseEntity<InputStreamResource> toAttachmentResponse(
      ContractWorkflowService.DownloadedContract file) {
    ResponseEntity.BodyBuilder builder =
        ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(file.contentType()))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment()
                    .filename(file.fileName(), StandardCharsets.UTF_8)
                    .build()
                    .toString());
    if (file.sizeBytes() != null) {
      builder.contentLength(file.sizeBytes());
    }
    return builder.body(new InputStreamResource(file.stream()));
  }

  private static String extractClientIp(HttpServletRequest request) {
    if (request == null) {
      return "127.0.0.1";
    }
    String forwarded = request.getHeader("X-Forwarded-For");
    if (forwarded != null && !forwarded.isBlank()) {
      return forwarded.split(",")[0].trim();
    }
    return request.getRemoteAddr() != null ? request.getRemoteAddr() : "127.0.0.1";
  }

  private static UUID actorId(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }
}
