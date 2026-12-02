package com.smartdroneinspection.notifications.api;

import com.smartdroneinspection.notifications.realtime.RealtimeTicketStore;
import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Issues short-lived WebSocket handshake tickets for authenticated portal sessions. */
@RestController
@RequestMapping("/api/v1/realtime")
public class RealtimeController {

  private final RealtimeTicketStore ticketStore;
  private final UserAccess userAccess;

  public RealtimeController(RealtimeTicketStore ticketStore, UserAccess userAccess) {
    this.ticketStore = ticketStore;
    this.userAccess = userAccess;
  }

  public record WsTicketResponse(String ticket, int expiresInSeconds) {}

  @PostMapping("/ws-ticket")
  @PreAuthorize("isAuthenticated()")
  public ApiResponse<WsTicketResponse> issueWebSocketTicket(@AuthenticationPrincipal Jwt jwt) {
    UUID actorId = subject(jwt);
    if (userAccess.findActiveUser(actorId).isEmpty()) {
      throw new BusinessException(
          HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Active authenticated user required");
    }
    return ApiResponse.success(new WsTicketResponse(ticketStore.issue(actorId), 30));
  }

  private static UUID subject(Jwt jwt) {
    if (jwt == null || jwt.getSubject() == null) {
      throw new BusinessException(
          HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required");
    }
    try {
      return UUID.fromString(jwt.getSubject());
    } catch (IllegalArgumentException ex) {
      throw new BusinessException(
          HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "Subject is not a valid UUID");
    }
  }
}
