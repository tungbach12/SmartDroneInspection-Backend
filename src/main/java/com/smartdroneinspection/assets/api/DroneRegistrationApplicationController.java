package com.smartdroneinspection.assets.api;

import com.smartdroneinspection.assets.api.dto.request.ReviewDroneRegistrationApplicationRequest;
import com.smartdroneinspection.assets.api.dto.request.SubmitDroneRegistrationApplicationRequest;
import com.smartdroneinspection.assets.api.dto.response.DroneEvidenceUploadResponse;
import com.smartdroneinspection.assets.api.dto.response.DroneRegistrationApplicationPageResponse;
import com.smartdroneinspection.assets.api.dto.response.DroneRegistrationApplicationResponse;
import com.smartdroneinspection.assets.api.dto.response.InspectorDroneResponse;
import com.smartdroneinspection.assets.service.DroneEvidenceUploadService;
import com.smartdroneinspection.assets.service.DroneRegistrationApplicationService;
import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.storage.EvidenceUploadValidator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/drone-registration-applications")
public class DroneRegistrationApplicationController {
  private final DroneRegistrationApplicationService applications;
  private final DroneEvidenceUploadService evidenceUploads;

  public DroneRegistrationApplicationController(
      DroneRegistrationApplicationService applications,
      DroneEvidenceUploadService evidenceUploads) {
    this.applications = applications;
    this.evidenceUploads = evidenceUploads;
  }

  @PostMapping(path = "/evidence", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
  public ApiResponse<DroneEvidenceUploadResponse> uploadEvidence(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam String type,
      @RequestParam("file") MultipartFile file) {
    return ApiResponse.success(evidenceUploads.upload(subject(jwt), type, file));
  }

  @GetMapping("/{applicationId}/evidence/{type}")
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<InputStreamResource> evidence(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID applicationId,
      @PathVariable String type) {
    var content = applications.openEvidence(subject(jwt), applicationId, type);
    var disposition =
        EvidenceUploadValidator.DOCX_CONTENT_TYPE.equals(content.contentType())
            ? ContentDisposition.attachment().filename("technical-specs.docx").build()
            : ContentDisposition.inline().build();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(content.contentType()))
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .body(new InputStreamResource(content.stream()));
  }

  @GetMapping("/drones/{droneId}/image")
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<InputStreamResource> droneImage(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID droneId,
      @RequestParam(required = false, defaultValue = "0") int index) {
    var content = applications.openDroneImage(subject(jwt), droneId, index);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(content.contentType()))
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().build().toString())
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .body(new InputStreamResource(content.stream()));
  }

  @PostMapping
  @PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<DroneRegistrationApplicationResponse> submit(
      @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody SubmitDroneRegistrationApplicationRequest body,
      HttpServletRequest request) {
    return ApiResponse.success(
        applications.submit(
            subject(jwt),
            body,
            request.getRemoteAddr(),
            request.getHeader("User-Agent"),
            request.getHeader("X-Correlation-ID")));
  }

  @PostMapping("/{applicationId}/resubmit")
  @PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
  public ApiResponse<DroneRegistrationApplicationResponse> resubmit(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID applicationId,
      @Valid @RequestBody SubmitDroneRegistrationApplicationRequest body,
      HttpServletRequest request) {
    return ApiResponse.success(
        applications.resubmit(
            subject(jwt),
            applicationId,
            body,
            request.getRemoteAddr(),
            request.getHeader("User-Agent"),
            request.getHeader("X-Correlation-ID")));
  }

  @GetMapping("/mine")
  @PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
  public ApiResponse<List<DroneRegistrationApplicationResponse>> mine(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(applications.mine(subject(jwt)));
  }

  @GetMapping("/mine/drones")
  @PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
  public ApiResponse<List<InspectorDroneResponse>> inspectorDrones(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(applications.inspectorDrones(subject(jwt)));
  }

  @PatchMapping("/mine/drones/{droneId}/serviceability")
  @PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
  public ApiResponse<InspectorDroneResponse> updateMyDroneServiceability(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID droneId,
      @Valid @RequestBody
          com.smartdroneinspection.assets.api.dto.request.UpdateDroneServiceabilityRequest
              request) {
    return ApiResponse.success(
        applications.updateMyDroneServiceability(subject(jwt), droneId, request.serviceability()));
  }

  @DeleteMapping("/mine/drones/{droneId}")
  @PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
  public ApiResponse<Void> deleteMyDrone(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID droneId) {
    applications.deleteMyDrone(subject(jwt), droneId);
    return ApiResponse.success(null);
  }

  @GetMapping
  @PreAuthorize("hasAnyRole('" + Roles.ADMIN + "', '" + Roles.MANAGER + "')")
  public ApiResponse<DroneRegistrationApplicationPageResponse> listForReview(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "10") int pageSize,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String tier,
      @RequestParam(required = false) String search,
      @RequestParam(defaultValue = "NEWEST") String sort) {
    return ApiResponse.success(
        applications.listForReview(subject(jwt), page, pageSize, status, tier, search, sort));
  }

  @GetMapping("/pending")
  @PreAuthorize("hasAnyRole('" + Roles.ADMIN + "', '" + Roles.MANAGER + "')")
  public ApiResponse<List<DroneRegistrationApplicationResponse>> pending(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(applications.pending(subject(jwt)));
  }

  @GetMapping("/history")
  @PreAuthorize("hasAnyRole('" + Roles.ADMIN + "', '" + Roles.MANAGER + "')")
  public ApiResponse<List<DroneRegistrationApplicationResponse>> history(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(applications.history(subject(jwt)));
  }

  @PostMapping("/{applicationId}/approve")
  @PreAuthorize("hasRole('" + Roles.MANAGER + "')")
  public ApiResponse<DroneRegistrationApplicationResponse> approve(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID applicationId,
      HttpServletRequest request) {
    return ApiResponse.success(
        applications.approve(
            subject(jwt),
            applicationId,
            request.getRemoteAddr(),
            request.getHeader("User-Agent"),
            request.getHeader("X-Correlation-ID")));
  }

  @PostMapping("/{applicationId}/reject")
  @PreAuthorize("hasRole('" + Roles.MANAGER + "')")
  public ApiResponse<DroneRegistrationApplicationResponse> reject(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID applicationId,
      @Valid @RequestBody ReviewDroneRegistrationApplicationRequest body,
      HttpServletRequest request) {
    return ApiResponse.success(
        applications.reject(
            subject(jwt),
            applicationId,
            body,
            request.getRemoteAddr(),
            request.getHeader("User-Agent"),
            request.getHeader("X-Correlation-ID")));
  }

  private UUID subject(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }
}
