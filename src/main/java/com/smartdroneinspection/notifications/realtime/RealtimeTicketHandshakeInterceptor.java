package com.smartdroneinspection.notifications.realtime;

import com.smartdroneinspection.users.UserAccess;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/** Authenticates WebSocket upgrades by consuming a single-use handshake ticket. */
@Component
public class RealtimeTicketHandshakeInterceptor implements HandshakeInterceptor {

  public static final String ATTR_USER_ID = "realtimeUserId";

  private final RealtimeTicketStore ticketStore;
  private final UserAccess userAccess;

  public RealtimeTicketHandshakeInterceptor(
      RealtimeTicketStore ticketStore, UserAccess userAccess) {
    this.ticketStore = ticketStore;
    this.userAccess = userAccess;
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    if (!(request instanceof ServletServerHttpRequest servletRequest)) {
      response.setStatusCode(HttpStatus.UNAUTHORIZED);
      return false;
    }
    String ticket = servletRequest.getServletRequest().getParameter("ticket");
    Optional<UUID> userId = ticketStore.consume(ticket);
    if (userId.isEmpty() || userAccess.findActiveUser(userId.get()).isEmpty()) {
      response.setStatusCode(HttpStatus.UNAUTHORIZED);
      return false;
    }
    attributes.put(ATTR_USER_ID, userId.get());
    return true;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Exception exception) {}
}
