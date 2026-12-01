package com.smartdroneinspection.notifications.api;

import com.smartdroneinspection.notifications.api.dto.response.NotificationMarkAllReadResponse;
import com.smartdroneinspection.notifications.api.dto.response.NotificationPageResponse;
import com.smartdroneinspection.notifications.api.dto.response.NotificationResponse;
import com.smartdroneinspection.notifications.api.dto.response.NotificationUnreadCountResponse;
import com.smartdroneinspection.notifications.service.NotificationService;
import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.exception.BusinessException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

  private final NotificationService notificationService;

  public NotificationController(NotificationService notificationService) {
    this.notificationService = notificationService;
  }

  public ApiResponse<NotificationPageResponse> list(
      Jwt jwt, int page, int pageSize, boolean unreadOnly) {
    return list(jwt, page, pageSize, unreadOnly, null);
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<NotificationPageResponse> list(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize,
      @RequestParam(defaultValue = "false") boolean unreadOnly,
      @RequestParam(required = false) String category) {
    UUID userId = subject(jwt);
    if (category == null || category.isBlank()) {
      return ApiResponse.success(notificationService.list(userId, page, pageSize, unreadOnly));
    }
    return ApiResponse.success(
        notificationService.list(userId, page, pageSize, unreadOnly, category));
  }

  @GetMapping("/unread-count")
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<NotificationUnreadCountResponse> unreadCount(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(notificationService.unreadCount(subject(jwt)));
  }

  @RequestMapping(
      value = "/{id}/read",
      method = {RequestMethod.PATCH, RequestMethod.PUT})
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<NotificationResponse> markRead(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return ApiResponse.success(notificationService.markRead(subject(jwt), id));
  }

  @RequestMapping(
      value = "/read-all",
      method = {RequestMethod.PATCH, RequestMethod.PUT, RequestMethod.POST})
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<NotificationMarkAllReadResponse> markAllRead(
      @AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(notificationService.markAllRead(subject(jwt)));
  }

  private static UUID subject(Jwt jwt) {
    if (jwt == null || jwt.getSubject() == null) {
      throw new BusinessException(
          HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required");
    }
    try {
      return UUID.fromString(jwt.getSubject());
    } catch (IllegalArgumentException e) {
      throw new BusinessException(
          HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Subject is not a valid UUID");
    }
  }
}
