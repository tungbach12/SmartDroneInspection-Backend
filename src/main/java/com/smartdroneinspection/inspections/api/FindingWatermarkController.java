package com.smartdroneinspection.inspections.api;

import com.smartdroneinspection.inspections.service.DetectedImageWatermarkService;
import com.smartdroneinspection.inspections.service.DetectedImageWatermarkService.StampedImage;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Non-destructive GPS, timestamp, and defect-box watermark export for inspection finding images.
 */
@RestController
@RequestMapping("/api/v1/inspections/{inspectionId}/findings")
public class FindingWatermarkController {

  private final DetectedImageWatermarkService watermarkService;

  public FindingWatermarkController(DetectedImageWatermarkService watermarkService) {
    this.watermarkService = watermarkService;
  }

  @GetMapping("/{findingId}/stamped-image")
  @PreAuthorize("hasAnyRole('INSPECTOR', 'CUSTOMER', 'MANAGER', 'ADMIN')")
  public ResponseEntity<byte[]> downloadStampedImage(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID inspectionId,
      @PathVariable UUID findingId,
      @RequestParam(defaultValue = "false") boolean download) {
    StampedImage image =
        watermarkService.renderStampedFindingImage(
            UUID.fromString(jwt.getSubject()), inspectionId, findingId);
    ContentDisposition disposition =
        (download ? ContentDisposition.attachment() : ContentDisposition.inline())
            .filename(image.fileName(), StandardCharsets.UTF_8)
            .build();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(image.contentType()))
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300")
        .body(image.bytes());
  }
}
