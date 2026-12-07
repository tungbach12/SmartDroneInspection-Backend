package com.smartdroneinspection.inspections.api;

import com.smartdroneinspection.inspections.api.dto.request.UpdatePlatformMediaSettingsRequest;
import com.smartdroneinspection.inspections.api.dto.response.PlatformMediaSettingsResponse;
import com.smartdroneinspection.inspections.service.PlatformMediaSettingsService;
import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/platform/media-settings")
public class PlatformMediaSettingsController {

  private final PlatformMediaSettingsService mediaSettings;

  public PlatformMediaSettingsController(PlatformMediaSettingsService mediaSettings) {
    this.mediaSettings = mediaSettings;
  }

  public record ClientMediaPolicyResponse(
      boolean imageCompressionEnabled,
      int imageMaxLongEdge,
      int imageJpegQuality,
      boolean videoCompressionEnabled,
      int videoMaxWidth,
      int videoMaxHeight) {}

  @GetMapping("/client-policy")
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<ClientMediaPolicyResponse> getClientPolicy() {
    MediaCompressionPolicy policy = mediaSettings.getMediaCompressionPolicy();
    return ApiResponse.success(
        new ClientMediaPolicyResponse(
            policy.imageCompressionEnabled(),
            policy.imageMaxLongEdge(),
            policy.imageJpegQuality(),
            policy.videoCompressionEnabled(),
            policy.videoMaxWidth(),
            policy.videoMaxHeight()));
  }

  @GetMapping
  @PreAuthorize("hasRole('ADMIN')")
  public ApiResponse<PlatformMediaSettingsResponse> getSettings(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(mediaSettings.getSettings(actorId(jwt)));
  }

  @PutMapping
  @PreAuthorize("hasRole('ADMIN')")
  public ApiResponse<PlatformMediaSettingsResponse> updateSettings(
      @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody UpdatePlatformMediaSettingsRequest request) {
    return ApiResponse.success(mediaSettings.updateSettings(actorId(jwt), request));
  }

  private static UUID actorId(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }
}
