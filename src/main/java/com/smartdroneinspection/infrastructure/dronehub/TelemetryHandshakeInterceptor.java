package com.smartdroneinspection.infrastructure.dronehub;

import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/** Authenticates companion telemetry bridge WebSockets using single-use or active resume tokens. */
class TelemetryHandshakeInterceptor implements HandshakeInterceptor {

  static final String ATTR_INSPECTION_ID = "telemetryInspectionId";
  static final String ATTR_FIELD_SESSION_ID = "telemetryFieldSessionId";

  private final TelemetryBridgeTicketStore ticketStore;
  private final RemoteTelemetrySessionStore sessionStore;

  TelemetryHandshakeInterceptor(
      TelemetryBridgeTicketStore ticketStore, RemoteTelemetrySessionStore sessionStore) {
    this.ticketStore = ticketStore;
    this.sessionStore = sessionStore;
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
    Optional<TelemetryBridgeTicketStore.TicketGrant> grant = ticketStore.consume(ticket);
    if (grant.isPresent()) {
      attributes.put(ATTR_INSPECTION_ID, grant.get().inspectionId());
      attributes.put(ATTR_FIELD_SESSION_ID, grant.get().fieldSessionId());
      return true;
    }

    String resumeToken = servletRequest.getServletRequest().getParameter("resumeToken");
    Optional<RemoteTelemetrySessionStore.SessionKey> resumed =
        sessionStore.resolveResumeToken(resumeToken);
    if (resumed.isPresent()) {
      attributes.put(ATTR_INSPECTION_ID, resumed.get().inspectionId());
      attributes.put(ATTR_FIELD_SESSION_ID, resumed.get().fieldSessionId());
      return true;
    }

    response.setStatusCode(HttpStatus.UNAUTHORIZED);
    return false;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Exception exception) {}
}
