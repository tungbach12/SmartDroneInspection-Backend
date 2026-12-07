package com.smartdroneinspection.infrastructure.dronehub;

import com.smartdroneinspection.infrastructure.dronehub.RemoteTelemetrySessionStore.TelemetryFrame;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Receives read-only MAVLink telemetry snapshots pushed by Inspector companion bridge apps. */
class TelemetryIngestWebSocketHandler extends TextWebSocketHandler {

  private static final Logger log = LoggerFactory.getLogger(TelemetryIngestWebSocketHandler.class);

  private final ObjectMapper objectMapper;
  private final RemoteTelemetrySessionStore sessionStore;

  TelemetryIngestWebSocketHandler(
      ObjectMapper objectMapper, RemoteTelemetrySessionStore sessionStore) {
    this.objectMapper = objectMapper;
    this.sessionStore = sessionStore;
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    UUID inspectionId = attrUuid(session, TelemetryHandshakeInterceptor.ATTR_INSPECTION_ID);
    UUID fieldSessionId = attrUuid(session, TelemetryHandshakeInterceptor.ATTR_FIELD_SESSION_ID);
    if (inspectionId == null || fieldSessionId == null) {
      closeSilently(session, CloseStatus.NOT_ACCEPTABLE);
      return;
    }
    String resumeToken = sessionStore.attachWebSocket(inspectionId, fieldSessionId, session);
    sendJson(
        session,
        Map.of(
            "type",
            "CONNECTED",
            "inspectionId",
            inspectionId.toString(),
            "fieldSessionId",
            fieldSessionId.toString(),
            "resumeToken",
            resumeToken));
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    UUID inspectionId = attrUuid(session, TelemetryHandshakeInterceptor.ATTR_INSPECTION_ID);
    UUID fieldSessionId = attrUuid(session, TelemetryHandshakeInterceptor.ATTR_FIELD_SESSION_ID);
    if (inspectionId == null || fieldSessionId == null) {
      closeSilently(session, CloseStatus.NOT_ACCEPTABLE);
      return;
    }

    JsonNode node;
    try {
      node = objectMapper.readTree(message.getPayload());
    } catch (Exception ex) {
      sendJson(session, Map.of("type", "ERROR", "code", "INVALID_JSON"));
      return;
    }

    String type = node.path("type").asString("");
    switch (type) {
      case "PING" -> sendJson(session, Map.of("type", "PONG"));
      case "TELEMETRY" ->
          sessionStore.recordTelemetry(inspectionId, fieldSessionId, parseFrame(node));
      case "DISCONNECT" -> closeSilently(session, CloseStatus.NORMAL);
      default -> sendJson(session, Map.of("type", "ERROR", "code", "UNKNOWN_MESSAGE_TYPE"));
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    detach(session);
  }

  @Override
  public void handleTransportError(WebSocketSession session, Throwable exception) {
    log.debug(
        "Telemetry ingest WebSocket transport error on {}: {}",
        session.getId(),
        exception.getMessage());
    detach(session);
  }

  private void detach(WebSocketSession session) {
    UUID inspectionId = attrUuid(session, TelemetryHandshakeInterceptor.ATTR_INSPECTION_ID);
    UUID fieldSessionId = attrUuid(session, TelemetryHandshakeInterceptor.ATTR_FIELD_SESSION_ID);
    if (inspectionId != null && fieldSessionId != null) {
      sessionStore.detachWebSocket(inspectionId, fieldSessionId, session.getId());
    }
  }

  private static TelemetryFrame parseFrame(JsonNode node) {
    return new TelemetryFrame(
        node.path("connected").asBoolean(true),
        nullableText(node, "signalState"),
        nullableDouble(node, "latitude"),
        nullableDouble(node, "longitude"),
        nullableDouble(node, "altitudeMeters"),
        nullableDouble(node, "groundSpeedMps"),
        nullableDouble(node, "headingDeg"),
        nullableInt(node, "batteryPercent"),
        nullableInt(node, "gpsFixType"),
        nullableInt(node, "satellitesVisible"),
        nullableText(node, "flightMode"),
        nullableBoolean(node, "armed"),
        nullableInt(node, "currentWaypoint"));
  }

  private static Double nullableDouble(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || value.isNull() || !value.isNumber() ? null : value.asDouble();
  }

  private static Integer nullableInt(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || value.isNull() || !value.isNumber() ? null : value.asInt();
  }

  private static Boolean nullableBoolean(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || value.isNull() || !value.isBoolean() ? null : value.asBoolean();
  }

  private static String nullableText(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || value.isNull() ? null : value.asString("");
  }

  private static UUID attrUuid(WebSocketSession session, String key) {
    Object value = session.getAttributes().get(key);
    return value instanceof UUID uuid ? uuid : null;
  }

  private void sendJson(WebSocketSession session, Map<String, Object> payload) {
    if (!session.isOpen()) {
      return;
    }
    try {
      session.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
    } catch (IOException ex) {
      log.debug("Unable to send telemetry WS message: {}", ex.getMessage());
    }
  }

  private static void closeSilently(WebSocketSession session, CloseStatus status) {
    try {
      if (session.isOpen()) {
        session.close(status);
      }
    } catch (IOException ignored) {
      // Ignore close failure
    }
  }
}
