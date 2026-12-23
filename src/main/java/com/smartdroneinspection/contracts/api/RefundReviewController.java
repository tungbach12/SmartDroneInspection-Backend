package com.smartdroneinspection.contracts.api;

import com.smartdroneinspection.contracts.service.RefundReviewService;
import com.smartdroneinspection.shared.api.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class RefundReviewController {
  private final RefundReviewService service;

  public RefundReviewController(RefundReviewService service) {
    this.service = service;
  }

  private UUID actor(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }

  @GetMapping("/refund-requests/reconciliation")
  public ApiResponse<?> reconciliation(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(service.reconciliation(actor(jwt)));
  }

  @GetMapping("/refund-requests/impacts")
  public ApiResponse<?> impacts(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(service.impacts(actor(jwt)));
  }

  @GetMapping("/customer/billing/summary")
  public ApiResponse<?> summary(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(service.summary(actor(jwt)));
  }

  @GetMapping("/contracts/requests/{id}/refund-eligibility")
  public ApiResponse<?> eligibility(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return ApiResponse.success(service.eligibility(actor(jwt), id));
  }

  @PostMapping("/contracts/requests/{id}/refund-requests")
  public ApiResponse<?> submit(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @Valid @RequestBody RefundReviewService.Submit input) {
    return ApiResponse.success(service.submit(actor(jwt), id, input));
  }

  @GetMapping("/refund-requests")
  public ApiResponse<?> list(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "0") int page) {
    return ApiResponse.success(service.list(actor(jwt), status, page));
  }

  @GetMapping("/refund-requests/{id}")
  public ApiResponse<?> detail(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return ApiResponse.success(service.detail(actor(jwt), id));
  }

  @GetMapping(value = "/refund-requests/{id}/confirmation", produces = "application/pdf")
  public org.springframework.http.ResponseEntity<byte[]> confirmation(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) throws java.io.IOException {
    return org.springframework.http.ResponseEntity.ok()
        .header(
            "Content-Disposition",
            "attachment; filename=\"hoan-tien-" + id.toString().substring(0, 8) + ".pdf\"")
        .header("Cache-Control", "private, no-store")
        .body(service.refundConfirmation(actor(jwt), id));
  }

  @GetMapping(
      value = "/refund-requests/{id}/documents/{kind}",
      produces = "application/octet-stream")
  public byte[] document(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable String kind) {
    return service.document(actor(jwt), id, kind);
  }

  @PostMapping("/refund-requests/{id}/decision")
  public ApiResponse<?> decide(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @Valid @RequestBody RefundReviewService.Decision input) {
    return ApiResponse.success(service.decide(actor(jwt), id, input));
  }

  @GetMapping("/admin/refund-policies")
  public ApiResponse<?> policies(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(service.policies(actor(jwt)));
  }

  @PostMapping("/admin/refund-policies")
  public ApiResponse<?> create(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RefundReviewService.PolicyInput input) {
    return ApiResponse.success(service.create(actor(jwt), input));
  }
}
