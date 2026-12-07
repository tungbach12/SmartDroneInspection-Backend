package com.smartdroneinspection.notifications.realtime;

import com.smartdroneinspection.shared.api.InspectionRealtimeAccessPort;
import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Real-time inspection & settlement WebSocket handler pushing domain transitions (acceptance,
 * customer settlement, inspector payout, report review/publish) to authorized portal clients.
 */
@Component
public class InspectionRealtimeWebSocketHandler extends TextWebSocketHandler {

  static final String TOPIC_MANAGER_FEED = "manager-feed";
  private static final String TOPIC_INSPECTION_PREFIX = "inspection:";
  private static final int SEND_TIME_LIMIT_MS = 10_000;
  private static final int BUFFER_SIZE_LIMIT_BYTES = 256 * 1024;

  private static final Logger log =
      LoggerFactory.getLogger(InspectionRealtimeWebSocketHandler.class);

  private final ObjectMapper objectMapper;
  private final Optional<InspectionRealtimeAccessPort> accessPort;

  private final ConcurrentHashMap<String, WebSocketSession> activeSessions =
      new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, Set<String>> sessionTopics = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, Set<String>> topicSessionIds = new ConcurrentHashMap<>();

  public InspectionRealtimeWebSocketHandler(
      ObjectMapper objectMapper, Optional<InspectionRealtimeAccessPort> accessPort) {
    this.objectMapper = objectMapper;
    this.accessPort = accessPort;
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    WebSocketSession safeSession =
        new ConcurrentWebSocketSessionDecorator(
            session, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT_BYTES);
    activeSessions.put(session.getId(), safeSession);
    sessionTopics.put(session.getId(), ConcurrentHashMap.newKeySet());
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    UUID userId =
        (UUID) session.getAttributes().get(RealtimeTicketHandshakeInterceptor.ATTR_USER_ID);
    if (userId == null) {
      closeSilently(session, CloseStatus.NOT_ACCEPTABLE);
      return;
    }

    JsonNode node;
    try {
      node = objectMapper.readTree(message.getPayload());
    } catch (Exception ex) {
      sendJson(session.getId(), Map.of("type", "ERROR", "code", "INVALID_JSON"));
      return;
    }

    String type = node.path("type").asString("");
    switch (type) {
      case "PING" ->
          sendJson(session.getId(), Map.of("type", "PONG", "timestamp", Instant.now().toString()));
      case "SUBSCRIBE_INSPECTION" ->
          handleSubscribeInspection(
              session.getId(), userId, node.path("inspectionId").asString(""));
      case "UNSUBSCRIBE_INSPECTION" ->
          unsubscribeTopic(
              session.getId(), TOPIC_INSPECTION_PREFIX + node.path("inspectionId").asString(""));
      case "SUBSCRIBE_MANAGER_FEED" -> handleSubscribeManagerFeed(session.getId(), userId);
      case "UNSUBSCRIBE_MANAGER_FEED" -> unsubscribeTopic(session.getId(), TOPIC_MANAGER_FEED);
      default -> sendJson(session.getId(), Map.of("type", "ERROR", "code", "UNKNOWN_MESSAGE_TYPE"));
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    cleanupSession(session.getId());
  }

  @Override
  public void handleTransportError(WebSocketSession session, Throwable exception) {
    log.debug(
        "WebSocket transport error for session {}: {}", session.getId(), exception.getMessage());
    cleanupSession(session.getId());
  }

  public void broadcastInspectionUpdate(
      UUID inspectionId, String eventName, Map<String, Object> details) {
    broadcast(inspectionId, eventName, details, true);
  }

  public void broadcastInspectionTelemetry(UUID inspectionId, Map<String, Object> details) {
    broadcast(inspectionId, "TELEMETRY_UPDATED", details, false);
  }

  private void broadcast(
      UUID inspectionId,
      String eventName,
      Map<String, Object> details,
      boolean includeManagerFeed) {
    if (inspectionId == null) {
      return;
    }
    String inspectionTopic = TOPIC_INSPECTION_PREFIX + inspectionId;
    Set<String> targets = ConcurrentHashMap.newKeySet();
    Set<String> inspectionSubscribers = topicSessionIds.get(inspectionTopic);
    if (inspectionSubscribers != null) {
      targets.addAll(inspectionSubscribers);
    }
    if (includeManagerFeed) {
      Set<String> managerSubscribers = topicSessionIds.get(TOPIC_MANAGER_FEED);
      if (managerSubscribers != null) {
        targets.addAll(managerSubscribers);
      }
    }
    if (targets.isEmpty()) {
      return;
    }

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("type", "INSPECTION_EVENT");
    payload.put("event", eventName);
    payload.put("inspectionId", inspectionId.toString());
    payload.put("timestamp", Instant.now().toString());
    if (details != null && !details.isEmpty()) {
      payload.putAll(details);
    }

    String serialized;
    try {
      serialized = objectMapper.writeValueAsString(payload);
    } catch (Exception ex) {
      log.warn("Failed to serialize WebSocket event {}: {}", eventName, ex.getMessage());
      return;
    }

    TextMessage frame = new TextMessage(serialized);
    for (String sessionId : targets) {
      sendFrame(sessionId, frame);
    }
  }

  private void handleSubscribeInspection(String sessionId, UUID userId, String rawInspectionId) {
    UUID inspectionId;
    try {
      inspectionId = UUID.fromString(rawInspectionId.trim());
    } catch (IllegalArgumentException ex) {
      sendJson(sessionId, Map.of("type", "ERROR", "code", "INVALID_INSPECTION_ID"));
      return;
    }

    boolean allowed =
        accessPort.map(port -> port.canSubscribeInspection(userId, inspectionId)).orElse(false);
    if (!allowed) {
      sendJson(
          sessionId,
          Map.of("type", "ERROR", "code", "FORBIDDEN", "inspectionId", inspectionId.toString()));
      return;
    }

    String topic = TOPIC_INSPECTION_PREFIX + inspectionId;
    subscribeTopic(sessionId, topic);
    sendJson(sessionId, Map.of("type", "SUBSCRIBED", "topic", topic));
  }

  private void handleSubscribeManagerFeed(String sessionId, UUID userId) {
    boolean allowed = accessPort.map(port -> port.canSubscribeManagerFeed(userId)).orElse(false);
    if (!allowed) {
      sendJson(sessionId, Map.of("type", "ERROR", "code", "FORBIDDEN"));
      return;
    }
    subscribeTopic(sessionId, TOPIC_MANAGER_FEED);
    sendJson(sessionId, Map.of("type", "SUBSCRIBED", "topic", TOPIC_MANAGER_FEED));
  }

  private void subscribeTopic(String sessionId, String topic) {
    sessionTopics.computeIfAbsent(sessionId, key -> ConcurrentHashMap.newKeySet()).add(topic);
    topicSessionIds.computeIfAbsent(topic, key -> ConcurrentHashMap.newKeySet()).add(sessionId);
  }

  private void unsubscribeTopic(String sessionId, String topic) {
    Set<String> topics = sessionTopics.get(sessionId);
    if (topics != null) {
      topics.remove(topic);
    }
    Set<String> sessions = topicSessionIds.get(topic);
    if (sessions != null) {
      sessions.remove(sessionId);
    }
  }

  private void cleanupSession(String sessionId) {
    activeSessions.remove(sessionId);
    Set<String> topics = sessionTopics.remove(sessionId);
    if (topics != null) {
      for (String topic : topics) {
        Set<String> sessions = topicSessionIds.get(topic);
        if (sessions != null) {
          sessions.remove(sessionId);
          if (sessions.isEmpty()) {
            topicSessionIds.remove(topic, sessions);
          }
        }
      }
    }
  }

  private void sendJson(String sessionId, Map<String, Object> body) {
    try {
      sendFrame(sessionId, new TextMessage(objectMapper.writeValueAsString(new HashMap<>(body))));
    } catch (Exception ex) {
      log.debug("Failed to encode WebSocket reply: {}", ex.getMessage());
    }
  }

  private void sendFrame(String sessionId, TextMessage frame) {
    WebSocketSession session = activeSessions.get(sessionId);
    if (session == null || !session.isOpen()) {
      cleanupSession(sessionId);
      return;
    }
    try {
      session.sendMessage(frame);
    } catch (IOException | IllegalStateException ex) {
      log.debug("Dropping unreachable WebSocket session {}: {}", sessionId, ex.getMessage());
      cleanupSession(sessionId);
    }
  }

  private static void closeSilently(WebSocketSession session, CloseStatus status) {
    try {
      session.close(status);
    } catch (IOException ignored) {
      // Ignore cleanup failures
    }
  }
}
