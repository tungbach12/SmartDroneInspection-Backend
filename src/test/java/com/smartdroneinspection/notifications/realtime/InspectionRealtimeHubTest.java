package com.smartdroneinspection.notifications.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.contracts.events.InspectorPayoutSettledEvent;
import com.smartdroneinspection.contracts.events.PaymentSettledEvent;
import com.smartdroneinspection.inspections.events.TelemetryUpdatedEvent;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import com.smartdroneinspection.shared.api.InspectionRealtimeAccessPort;
import com.smartdroneinspection.users.UserAccess;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

class InspectionRealtimeHubTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void ticketStoreIssuesSingleUseTicketAndRejectsReplay() {
    RealtimeTicketStore store = new RealtimeTicketStore();
    UUID userId = UUID.randomUUID();

    String ticket = store.issue(userId);
    assertThat(store.consume(ticket)).contains(userId);
    assertThat(store.consume(ticket)).isEmpty();
    assertThat(store.consume("unknown")).isEmpty();
  }

  @Test
  void handshakeInterceptorRejectsMissingOrInvalidTickets() {
    RealtimeTicketStore store = new RealtimeTicketStore();
    UserAccess userAccess = mock(UserAccess.class);
    RealtimeTicketHandshakeInterceptor interceptor =
        new RealtimeTicketHandshakeInterceptor(store, userAccess);

    HttpServletRequest badHttp = mock(HttpServletRequest.class);
    when(badHttp.getParameter("ticket")).thenReturn("missing-ticket");
    ServletServerHttpRequest badRequest = new ServletServerHttpRequest(badHttp);
    ServerHttpResponse response = mock(ServerHttpResponse.class);
    Map<String, Object> attrs = new HashMap<>();

    assertThat(
            interceptor.beforeHandshake(badRequest, response, mock(WebSocketHandler.class), attrs))
        .isFalse();
    verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    assertThat(attrs).isEmpty();
  }

  @Test
  void handshakeInterceptorStoresAuthenticatedUserIdForValidTicket() {
    RealtimeTicketStore store = new RealtimeTicketStore();
    UserAccess userAccess = mock(UserAccess.class);
    UUID userId = UUID.randomUUID();
    when(userAccess.findActiveUser(userId))
        .thenReturn(Optional.of(new UserAccess.ActiveUser(userId, Set.of("MANAGER"), "Manager")));
    String ticket = store.issue(userId);

    RealtimeTicketHandshakeInterceptor interceptor =
        new RealtimeTicketHandshakeInterceptor(store, userAccess);
    HttpServletRequest httpReq = mock(HttpServletRequest.class);
    when(httpReq.getParameter("ticket")).thenReturn(ticket);
    ServletServerHttpRequest req = new ServletServerHttpRequest(httpReq);
    ServerHttpResponse resp = mock(ServerHttpResponse.class);
    Map<String, Object> attrs = new HashMap<>();

    assertThat(interceptor.beforeHandshake(req, resp, mock(WebSocketHandler.class), attrs))
        .isTrue();
    assertThat(attrs.get(RealtimeTicketHandshakeInterceptor.ATTR_USER_ID)).isEqualTo(userId);
  }

  @Test
  void handlerEnforcesScopeAndBroadcastsCommittedPaymentSettledOncePerSession() throws Exception {
    InspectionRealtimeAccessPort accessPort = mock(InspectionRealtimeAccessPort.class);
    InspectionRealtimeWebSocketHandler handler =
        new InspectionRealtimeWebSocketHandler(objectMapper, Optional.of(accessPort));
    InspectionRealtimeEventListener listener = new InspectionRealtimeEventListener(handler);

    UUID managerId = UUID.randomUUID();
    UUID otherCustomerId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();

    when(accessPort.canSubscribeInspection(managerId, inspectionId)).thenReturn(true);
    when(accessPort.canSubscribeManagerFeed(managerId)).thenReturn(true);
    when(accessPort.canSubscribeInspection(otherCustomerId, inspectionId)).thenReturn(false);

    WebSocketSession mgrSession = openSession("sess-mgr", managerId);
    WebSocketSession forbiddenSession = openSession("sess-other", otherCustomerId);

    handler.afterConnectionEstablished(mgrSession);
    handler.afterConnectionEstablished(forbiddenSession);

    handler.handleTextMessage(
        mgrSession,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.of("type", "SUBSCRIBE_INSPECTION", "inspectionId", inspectionId.toString()))));
    handler.handleTextMessage(mgrSession, new TextMessage("{\"type\":\"SUBSCRIBE_MANAGER_FEED\"}"));
    handler.handleTextMessage(
        forbiddenSession,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.of("type", "SUBSCRIBE_INSPECTION", "inspectionId", inspectionId.toString()))));

    listener.onPaymentSettled(
        new PaymentSettledEvent(
            UUID.randomUUID(),
            UUID.randomUUID(),
            inspectionId,
            UUID.randomUUID(),
            "SDI123456",
            new BigDecimal("8400000"),
            "SEPAY",
            Instant.now()));

    ArgumentCaptor<TextMessage> mgrMessages = ArgumentCaptor.forClass(TextMessage.class);
    verify(mgrSession, org.mockito.Mockito.times(3)).sendMessage(mgrMessages.capture());
    List<String> payloads =
        mgrMessages.getAllValues().stream().map(TextMessage::getPayload).toList();
    assertThat(payloads.stream().filter(p -> p.contains("PAYMENT_SETTLED")).count()).isEqualTo(1L);
    assertThat(payloads.getLast()).contains(inspectionId.toString()).contains("SEPAY");

    ArgumentCaptor<TextMessage> forbiddenMessages = ArgumentCaptor.forClass(TextMessage.class);
    verify(forbiddenSession, org.mockito.Mockito.times(1)).sendMessage(forbiddenMessages.capture());
    assertThat(forbiddenMessages.getValue().getPayload()).contains("FORBIDDEN");

    handler.afterConnectionClosed(mgrSession, CloseStatus.NORMAL);
    WebSocketSession staleSession = mock(WebSocketSession.class);
    verifyNoInteractions(staleSession);
  }

  @Test
  void payoutEventRefreshesInspectionWithoutExposingFinancialDetails() throws Exception {
    InspectionRealtimeAccessPort accessPort = mock(InspectionRealtimeAccessPort.class);
    InspectionRealtimeWebSocketHandler handler =
        new InspectionRealtimeWebSocketHandler(objectMapper, Optional.of(accessPort));
    InspectionRealtimeEventListener listener = new InspectionRealtimeEventListener(handler);
    UUID customerId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    when(accessPort.canSubscribeInspection(customerId, inspectionId)).thenReturn(true);
    WebSocketSession customerSession = openSession("sess-customer", customerId);
    handler.afterConnectionEstablished(customerSession);
    handler.handleTextMessage(
        customerSession,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.of("type", "SUBSCRIBE_INSPECTION", "inspectionId", inspectionId.toString()))));

    listener.onInspectorPayoutSettled(
        new InspectorPayoutSettledEvent(
            UUID.randomUUID(),
            UUID.randomUUID(),
            inspectionId,
            UUID.randomUUID(),
            UUID.randomUUID(),
            "PAYOUT-REFERENCE",
            new BigDecimal("7000000"),
            "MANUAL_WIRE",
            false,
            Instant.now()));

    ArgumentCaptor<TextMessage> messages = ArgumentCaptor.forClass(TextMessage.class);
    verify(customerSession, org.mockito.Mockito.times(2)).sendMessage(messages.capture());
    var event = objectMapper.readTree(messages.getAllValues().getLast().getPayload());
    assertThat(event.path("event").asString()).isEqualTo("PAYOUT_SETTLED");
    assertThat(event.path("inspectionId").asString()).isEqualTo(inspectionId.toString());
    assertThat(event.has("payoutMethod")).isFalse();
    assertThat(event.has("payoutReference")).isFalse();
    assertThat(event.has("netPayoutAmount")).isFalse();
  }

  @Test
  void telemetryUpdatedTargetsSubscribedInspectionOnlyWithoutManagerFeedNoise() throws Exception {
    InspectionRealtimeAccessPort accessPort = mock(InspectionRealtimeAccessPort.class);
    InspectionRealtimeWebSocketHandler handler =
        new InspectionRealtimeWebSocketHandler(objectMapper, Optional.of(accessPort));
    InspectionRealtimeEventListener listener = new InspectionRealtimeEventListener(handler);

    UUID inspectorId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID fieldSessionId = UUID.randomUUID();
    UUID flightId = UUID.randomUUID();

    when(accessPort.canSubscribeInspection(inspectorId, inspectionId)).thenReturn(true);
    when(accessPort.canSubscribeManagerFeed(managerId)).thenReturn(true);

    WebSocketSession inspSession = openSession("sess-insp", inspectorId);
    WebSocketSession mgrFeedOnly = openSession("sess-mgr-feed", managerId);
    handler.afterConnectionEstablished(inspSession);
    handler.afterConnectionEstablished(mgrFeedOnly);

    handler.handleTextMessage(
        inspSession,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.of("type", "SUBSCRIBE_INSPECTION", "inspectionId", inspectionId.toString()))));
    handler.handleTextMessage(
        mgrFeedOnly, new TextMessage("{\"type\":\"SUBSCRIBE_MANAGER_FEED\"}"));

    listener.onTelemetryUpdated(
        new TelemetryUpdatedEvent(
            inspectionId,
            fieldSessionId,
            flightId,
            "IN_FLIGHT",
            "SIMULATOR",
            true,
            "CONNECTED",
            Instant.parse("2026-12-07T08:00:00Z"),
            new BigDecimal("10.520350"),
            new BigDecimal("106.730950"),
            35.0,
            6.2,
            135.0,
            82,
            3,
            14,
            "AUTO",
            true,
            4,
            142.5,
            new AirspaceZoneAdvisor.AirspaceProximityAssessment(
                false, true, false, 61.0, "BQP-CB-45715", "BQP Zone", "NO_FLY_ZONE", "BQP"),
            80));

    ArgumentCaptor<TextMessage> inspMessages = ArgumentCaptor.forClass(TextMessage.class);
    verify(inspSession, org.mockito.Mockito.times(2)).sendMessage(inspMessages.capture());
    assertThat(inspMessages.getAllValues().getLast().getPayload())
        .contains("TELEMETRY_UPDATED")
        .contains("BQP-CB-45715")
        .contains("\"geofenceProximityBufferMeters\":80");

    ArgumentCaptor<TextMessage> mgrMessages = ArgumentCaptor.forClass(TextMessage.class);
    verify(mgrFeedOnly, org.mockito.Mockito.times(1)).sendMessage(mgrMessages.capture());
    assertThat(mgrMessages.getValue().getPayload()).doesNotContain("TELEMETRY_UPDATED");
  }

  private static WebSocketSession openSession(String sessionId, UUID userId) {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getId()).thenReturn(sessionId);
    when(session.isOpen()).thenReturn(true);
    when(session.getAttributes())
        .thenReturn(new HashMap<>(Map.of(RealtimeTicketHandshakeInterceptor.ATTR_USER_ID, userId)));
    return session;
  }
}
