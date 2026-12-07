package com.smartdroneinspection.contracts.api;

import com.smartdroneinspection.contracts.api.dto.response.GatewayTransactionPageResponse;
import com.smartdroneinspection.contracts.service.GatewayTransactionAuditService;
import com.smartdroneinspection.shared.api.ApiResponse;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only inbound payment gateway webhook/IPN audit endpoint for Managers and Administrators. */
@RestController
@RequestMapping("/api/v1/finance/gateway-transactions")
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
public class GatewayTransactionAuditController {

  private final GatewayTransactionAuditService auditService;

  public GatewayTransactionAuditController(GatewayTransactionAuditService auditService) {
    this.auditService = auditService;
  }

  @GetMapping
  public ApiResponse<GatewayTransactionPageResponse> list(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "25") int size,
      @RequestParam(required = false) String gateway,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) Long orderCode,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) String search) {
    return ApiResponse.success(
        auditService.list(page, size, gateway, status, orderCode, from, to, search));
  }
}
