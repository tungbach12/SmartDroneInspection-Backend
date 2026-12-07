package com.smartdroneinspection.inspections.api;

import com.smartdroneinspection.inspections.api.dto.response.AdminFlightLogPageResponse;
import com.smartdroneinspection.inspections.service.AdminFlightLogService;
import com.smartdroneinspection.shared.api.ApiResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Centralized flight telemetry & sortie history endpoint for platform administrators. */
@RestController
@RequestMapping("/api/v1/admin/flight-logs")
@PreAuthorize("hasRole('ADMIN')")
public class AdminFlightLogController {

  private final AdminFlightLogService flightLogService;

  public AdminFlightLogController(AdminFlightLogService flightLogService) {
    this.flightLogService = flightLogService;
  }

  @GetMapping
  public ApiResponse<AdminFlightLogPageResponse> list(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "25") int size,
      @RequestParam(required = false) UUID inspectorId,
      @RequestParam(required = false) UUID inspectionId,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String telemetrySource,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) String query) {
    return ApiResponse.success(
        flightLogService.list(
            page, size, inspectorId, inspectionId, status, telemetrySource, from, to, query));
  }
}
