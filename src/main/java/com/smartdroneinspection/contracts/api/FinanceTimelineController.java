package com.smartdroneinspection.contracts.api;

import com.smartdroneinspection.contracts.service.FinanceTimelineService;
import com.smartdroneinspection.shared.api.ApiResponse;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/contracts/finance-timeline/{occurrenceId}")
public class FinanceTimelineController {
  private final FinanceTimelineService service;

  public FinanceTimelineController(FinanceTimelineService service) {
    this.service = service;
  }

  @GetMapping
  public ApiResponse<FinanceTimelineService.Timeline> get(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID occurrenceId) {
    return ApiResponse.success(service.timeline(UUID.fromString(jwt.getSubject()), occurrenceId));
  }

  @GetMapping("/refunds/{refundId}/receipt")
  public ResponseEntity<byte[]> receipt(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID occurrenceId,
      @PathVariable UUID refundId) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.APPLICATION_PDF)
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=refund-" + refundId + ".pdf")
        .body(service.refundReceipt(UUID.fromString(jwt.getSubject()), occurrenceId, refundId));
  }

  @GetMapping("/proofs/{proofId}")
  public ResponseEntity<byte[]> download(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID occurrenceId,
      @PathVariable UUID proofId) {
    var file = service.download(UUID.fromString(jwt.getSubject()), occurrenceId, proofId);
    String extension = file.type().equals("application/pdf") ? "pdf" : file.type().substring(6);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType(file.type()))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=receipt-" + proofId + "." + extension)
        .body(file.bytes());
  }
}
