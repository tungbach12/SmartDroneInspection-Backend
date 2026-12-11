package com.smartdroneinspection.infrastructure.dronehub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.inspections.spi.TelemetryFrameObserver;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

class RemoteTelemetryIngestTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void bridgeTicketsAreSingleUseAndHandshakeSupportsResumeTokens() throws Exception {
    TelemetryBridgeTicketStore ticketStore = new TelemetryBridgeTicketStore();
    RemoteTelemetrySessionStore sessionStore = new RemoteTelemetrySessionStore(objectMapper);
    TelemetryHandshakeInterceptor interceptor =
        new TelemetryHandshakeInterceptor(ticketStore, sessionStore);
    TelemetryIngestWebSocketHandler handler =
        new TelemetryIngestWebSocketHandler(objectMapper, sessionStore);

    UUID actorId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID slotId = UUID.randomUUID();

    sessionStore.prepareSession(inspectionId, slotId);
    String ticket = ticketStore.issue(actorId, inspectionId, slotId);

    HttpServletRequest goodReq = mock(HttpServletRequest.class);
    when(goodReq.getParameter("ticket")).thenReturn(ticket);
    Map<String, Object> attrs = new HashMap<>();
    ServerHttpResponse okResp = mock(ServerHttpResponse.class);
    assertThat(
            interceptor.beforeHandshake(
                new ServletServerHttpRequest(goodReq), okResp, mock(WebSocketHandler.class), attrs))
        .isTrue();
    assertThat(attrs.get(TelemetryHandshakeInterceptor.ATTR_INSPECTION_ID)).isEqualTo(inspectionId);
    assertThat(attrs.get(TelemetryHandshakeInterceptor.ATTR_FIELD_SESSION_ID)).isEqualTo(slotId);

    // Ticket replay rejected
    HttpServletRequest replayReq = mock(HttpServletRequest.class);
    when(replayReq.getParameter("ticket")).thenReturn(ticket);
    ServerHttpResponse badResp = mock(ServerHttpResponse.class);
    assertThat(
            interceptor.beforeHandshake(
                new ServletServerHttpRequest(replayReq),
                badResp,
                mock(WebSocketHandler.class),
                new HashMap<>()))
        .isFalse();
    verify(badResp).setStatusCode(HttpStatus.UNAUTHORIZED);

    // Connect and extract resumeToken
    WebSocketSession ws = mockSession("ws-1", inspectionId, slotId);
    handler.afterConnectionEstablished(ws);
    String connectedPayload = captureLastSentText(ws);
    String resumeToken = objectMapper.readTree(connectedPayload).path("resumeToken").asString();
    assertThat(resumeToken).isNotBlank();

    // Resume token authorizes reconnect while flight is open
    HttpServletRequest resumeReq = mock(HttpServletRequest.class);
    when(resumeReq.getParameter("resumeToken")).thenReturn(resumeToken);
    assertThat(
            interceptor.beforeHandshake(
                new ServletServerHttpRequest(resumeReq),
                mock(ServerHttpResponse.class),
                mock(WebSocketHandler.class),
                new HashMap<>()))
        .isTrue();

    // Completing flight freezes report and invalidates resume token
    sessionStore.flightReport(inspectionId, slotId, Instant.now());
    ServerHttpResponse postCompleteResp = mock(ServerHttpResponse.class);
    assertThat(
            interceptor.beforeHandshake(
                new ServletServerHttpRequest(resumeReq),
                postCompleteResp,
                mock(WebSocketHandler.class),
                new HashMap<>()))
        .isFalse();
    verify(postCompleteResp).setStatusCode(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void isolatesConcurrentInspectorsAndComputesHaversineAndReport() throws Exception {
    TelemetryBridgeTicketStore ticketStore = new TelemetryBridgeTicketStore();
    RemoteTelemetrySessionStore sessionStore = new RemoteTelemetrySessionStore(objectMapper);
    SmartDroneHubClient legacyClient = mock(SmartDroneHubClient.class);
    RoutingSmartDroneHubPort port =
        new RoutingSmartDroneHubPort(legacyClient, sessionStore, ticketStore);
    TelemetryIngestWebSocketHandler handler =
        new TelemetryIngestWebSocketHandler(objectMapper, sessionStore);

    UUID inspector1 = UUID.randomUUID();
    UUID inspector2 = UUID.randomUUID();
    UUID insp1 = UUID.randomUUID();
    UUID slot1 = UUID.randomUUID();
    UUID insp2 = UUID.randomUUID();
    UUID slot2 = UUID.randomUUID();

    port.issueBridgeTicket(inspector1, insp1, slot1);
    port.issueBridgeTicket(inspector2, insp2, slot2);

    WebSocketSession ws1 = mockSession("ws-a", insp1, slot1);
    WebSocketSession ws2 = mockSession("ws-b", insp2, slot2);
    handler.afterConnectionEstablished(ws1);
    handler.afterConnectionEstablished(ws2);

    handler.handleTextMessage(ws1, new TextMessage("{\"type\":\"PING\"}"));
    assertThat(captureLastSentText(ws1)).contains("PONG");

    // Inspector 1 flies in HCMC; Null Island (0, 0) must be ignored
    handler.handleTextMessage(
        ws1,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.of(
                    "type",
                    "TELEMETRY",
                    "connected",
                    true,
                    "latitude",
                    0.0,
                    "longitude",
                    0.0,
                    "altitudeMeters",
                    15.0,
                    "batteryPercent",
                    95,
                    "flightMode",
                    "GUIDED",
                    "armed",
                    true,
                    "currentWaypoint",
                    1))));
    handler.handleTextMessage(
        ws1,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.ofEntries(
                    Map.entry("type", "TELEMETRY"),
                    Map.entry("connected", true),
                    Map.entry("latitude", 10.762622),
                    Map.entry("longitude", 106.660172),
                    Map.entry("altitudeMeters", 25.0),
                    Map.entry("groundSpeedMps", 4.2),
                    Map.entry("headingDeg", 90.0),
                    Map.entry("batteryPercent", 92),
                    Map.entry("flightMode", "AUTO"),
                    Map.entry("armed", true),
                    Map.entry("currentWaypoint", 2)))));
    handler.handleTextMessage(
        ws1,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.ofEntries(
                    Map.entry("type", "TELEMETRY"),
                    Map.entry("connected", true),
                    Map.entry("latitude", 10.763022),
                    Map.entry("longitude", 106.660172),
                    Map.entry("altitudeMeters", 32.5),
                    Map.entry("groundSpeedMps", 3.8),
                    Map.entry("headingDeg", 180.0),
                    Map.entry("batteryPercent", 88),
                    Map.entry("flightMode", "RTL"),
                    Map.entry("armed", true),
                    Map.entry("currentWaypoint", 3)))));

    // Inspector 2 flies simultaneously in Hanoi
    handler.handleTextMessage(
        ws2,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.of(
                    "type",
                    "TELEMETRY",
                    "connected",
                    true,
                    "latitude",
                    21.028511,
                    "longitude",
                    105.804817,
                    "altitudeMeters",
                    40.0,
                    "batteryPercent",
                    77,
                    "flightMode",
                    "LOITER",
                    "armed",
                    true))));

    var t1 = port.missionTelemetry(insp1, slot1);
    var t2 = port.missionTelemetry(insp2, slot2);
    assertThat(t1.connected()).isTrue();
    assertThat(t1.telemetrySource()).isEqualTo("MISSION_PLANNER_MAVLINK");
    assertThat(t1.missionState()).isEqualTo("RETURNING");
    assertThat(t1.latitude()).isEqualByComparingTo(new BigDecimal("10.763022"));
    assertThat(t1.distanceFlownMeters()).isGreaterThan(40.0);

    assertThat(t2.connected()).isTrue();
    assertThat(t2.missionState()).isEqualTo("IN_FLIGHT");
    assertThat(t2.latitude()).isEqualByComparingTo(new BigDecimal("21.028511"));
    assertThat(t2.batteryPercent()).isEqualTo(77);
    assertThat(t2.distanceFlownMeters()).isEqualTo(0.0);

    var report1 = port.flightReport(insp1, slot1, Instant.now());
    assertThat(report1.telemetrySource()).isEqualTo("MISSION_PLANNER_MAVLINK");
    assertThat(report1.startBatteryPercent()).isEqualTo(95);
    assertThat(report1.endBatteryPercent()).isEqualTo(88);
    assertThat(report1.maxAltitudeMeters()).isEqualTo(32.5);
    assertThat(report1.flightTrace()).hasSize(2);
    assertThat(report1.note()).isEqualTo("Telemetry is live MAVLink data.");

    // Unregistered slots delegate to legacy SmartDroneHubClient
    UUID otherInsp = UUID.randomUUID();
    UUID otherSlot = UUID.randomUUID();
    SmartDroneHubPort.Telemetry legacyTelemetry =
        new SmartDroneHubPort.Telemetry(
            otherInsp,
            otherSlot,
            "READY",
            "MISSION_PLANNER_MAVLINK",
            false,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            0.0);
    when(legacyClient.missionTelemetry(otherInsp, otherSlot)).thenReturn(legacyTelemetry);
    assertThat(port.missionTelemetry(otherInsp, otherSlot)).isSameAs(legacyTelemetry);

    // Explicit legacy createMission clears prior remote session
    SmartDroneHubPort.MissionRequest req =
        new SmartDroneHubPort.MissionRequest(insp1, slot1, "Bridge", null, null, List.of(), "AUTO");
    port.createMission(req);
    verify(legacyClient).createMission(req);
    assertThat(sessionStore.hasSession(insp1, slot1)).isFalse();
  }

  @Test
  void telemetryHardening_rejectsGpsSpikesSuppressesJitterAndTracksDegradedSignal() {
    ObjectMapper objectMapper = new ObjectMapper();
    TelemetryFrameObserver observer = mock(TelemetryFrameObserver.class);
    @SuppressWarnings("unchecked")
    ObjectProvider<TelemetryFrameObserver> observerProvider = mock(ObjectProvider.class);
    when(observerProvider.getIfAvailable()).thenReturn(observer);
    RemoteTelemetrySessionStore sessionStore =
        new RemoteTelemetrySessionStore(objectMapper, observerProvider);
    UUID inspId = UUID.randomUUID();
    UUID slotId = UUID.randomUUID();
    sessionStore.prepareSession(inspId, slotId);

    Instant t0 = Instant.parse("2026-12-06T10:00:00Z");
    sessionStore.recordTelemetry(
        inspId,
        slotId,
        new RemoteTelemetrySessionStore.TelemetryFrame(
            true, "CONNECTED", 10.762622, 106.660172, 20.0, 2.5, 90.0, 90, 3, 12, "AUTO", true, 1),
        t0);

    // Sub-threshold hover jitter (~0.5 m) should not append a second trace point
    sessionStore.recordTelemetry(
        inspId,
        slotId,
        new RemoteTelemetrySessionStore.TelemetryFrame(
            true, "CONNECTED", 10.762627, 106.660175, 20.1, 0.1, 90.0, 90, 3, 12, "AUTO", true, 1),
        t0.plusSeconds(1));

    // Sudden GPS teleport jump (> 500 m in 1 s = > 60 m/s) must be rejected
    sessionStore.recordTelemetry(
        inspId,
        slotId,
        new RemoteTelemetrySessionStore.TelemetryFrame(
            true, "CONNECTED", 10.770000, 106.660172, 20.0, 2.0, 90.0, 89, 3, 11, "AUTO", true, 1),
        t0.plusSeconds(2));

    org.mockito.ArgumentCaptor<SmartDroneHubPort.Telemetry> emittedCaptor =
        org.mockito.ArgumentCaptor.forClass(SmartDroneHubPort.Telemetry.class);
    verify(observer, times(3)).onLiveTelemetry(emittedCaptor.capture());
    assertThat(emittedCaptor.getAllValues())
        .allSatisfy(
            emitted -> assertThat(emitted.latitude()).isLessThan(new BigDecimal("10.765000")));

    var activeSnap = sessionStore.telemetry(inspId, slotId, t0.plusSeconds(3));
    assertThat(activeSnap.connected()).isTrue();
    assertThat(activeSnap.signalState()).isEqualTo("CONNECTED");
    assertThat(activeSnap.gpsFixType()).isEqualTo(3);
    assertThat(activeSnap.satellitesVisible()).isEqualTo(11);
    assertThat(activeSnap.latitude()).isEqualByComparingTo(new BigDecimal("10.762627"));

    // 5s < age <= 15s keeps last coordinates alive with DEGRADED signalState
    var degradedSnap = sessionStore.telemetry(inspId, slotId, t0.plusSeconds(10));
    assertThat(degradedSnap.connected()).isTrue();
    assertThat(degradedSnap.signalState()).isEqualTo("DEGRADED");
    assertThat(degradedSnap.latitude()).isEqualByComparingTo(new BigDecimal("10.762627"));

    // > 15s transitions to DISCONNECTED and drops stale metrics
    var disconnectedSnap = sessionStore.telemetry(inspId, slotId, t0.plusSeconds(18));
    assertThat(disconnectedSnap.connected()).isFalse();
    assertThat(disconnectedSnap.signalState()).isEqualTo("DISCONNECTED");
    assertThat(disconnectedSnap.latitude()).isNull();

    var report = sessionStore.flightReport(inspId, slotId, t0.plusSeconds(20));
    assertThat(report.flightTrace()).hasSize(1);
    assertThat(report.distanceFlownMeters()).isLessThan(2.0);
  }

  @Test
  void ingestsExtendedDebugDiagnosticsAndEventsIntoFrozenFlightReport() throws Exception {
    TelemetryBridgeTicketStore ticketStore = new TelemetryBridgeTicketStore();
    RemoteTelemetrySessionStore sessionStore = new RemoteTelemetrySessionStore(objectMapper);
    TelemetryIngestWebSocketHandler handler =
        new TelemetryIngestWebSocketHandler(objectMapper, sessionStore);

    UUID actorId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID slotId = UUID.randomUUID();

    sessionStore.prepareSession(inspectionId, slotId);
    ticketStore.issue(actorId, inspectionId, slotId);
    WebSocketSession ws = mockSession("ws-dbg", inspectionId, slotId);
    handler.afterConnectionEstablished(ws);

    handler.handleTextMessage(
        ws,
        new TextMessage(
            objectMapper.writeValueAsString(
                Map.ofEntries(
                    Map.entry("type", "TELEMETRY"),
                    Map.entry("connected", true),
                    Map.entry("signalState", "CONNECTED"),
                    Map.entry("latitude", 10.9522),
                    Map.entry("longitude", 106.7166),
                    Map.entry("altitudeMeters", 5.5),
                    Map.entry("groundSpeedMps", 1.2),
                    Map.entry("headingDeg", 45.0),
                    Map.entry("batteryPercent", 94),
                    Map.entry("gpsFixType", 3),
                    Map.entry("satellitesVisible", 21),
                    Map.entry("flightMode", "LOITER"),
                    Map.entry("armed", true),
                    Map.entry(
                        "debug",
                        Map.ofEntries(
                            Map.entry("mavlinkSource", "UDP:14550 (10.0.0.1)"),
                            Map.entry("batteryVoltageV", 24.15),
                            Map.entry("batteryCurrentA", 16.4),
                            Map.entry("hdop", 0.65),
                            Map.entry("vdop", 0.92),
                            Map.entry("rollDeg", -5.2),
                            Map.entry("pitchDeg", 1.4),
                            Map.entry("yawDeg", 45.0),
                            Map.entry(
                                "rcChannels", List.of(1480, 1504, 1520, 1495, 2000, 999, 999, 999)),
                            Map.entry("rcRssi", 98),
                            Map.entry(
                                "servoOutputs",
                                List.of(1000, 1000, 1320, 1340, 1275, 1290, 1000, 1000)),
                            Map.entry("vibrationX", 14.5),
                            Map.entry("vibrationY", 18.2),
                            Map.entry("vibrationZ", 42.1),
                            Map.entry("clipping0", 0),
                            Map.entry("clipping1", 2),
                            Map.entry("clipping2", 0),
                            Map.entry("ekfFlags", 831),
                            Map.entry("ekfCompassVariance", 0.61),
                            Map.entry("ekfPosHorizVariance", 0.14),
                            Map.entry("ekfPosVertVariance", 0.05),
                            Map.entry("ekfVelocityVariance", 0.03),
                            Map.entry("boardVoltageV", 4.40),
                            Map.entry("radioRssi", 190),
                            Map.entry("radioRemRssi", 188),
                            Map.entry("radioTxBuf", 25),
                            Map.entry("radioRxErrors", 3))),
                    Map.entry(
                        "debugEvents",
                        List.of(
                            Map.of(
                                "recordedAt",
                                "2026-12-10T06:00:01.000Z",
                                "category",
                                "STATUSTEXT",
                                "severity",
                                "WARNING",
                                "message",
                                "EKF3 IMU0 mag yaw error")))))));

    var report = sessionStore.flightReport(inspectionId, slotId, Instant.now());
    assertThat(report.debugLog()).isNotNull();
    var dbg = report.debugLog();
    assertThat(dbg.bridgeSource()).isEqualTo("UDP:14550 (10.0.0.1)");
    assertThat(dbg.framesIngested()).isEqualTo(1);
    assertThat(dbg.summary().minVoltageV()).isEqualTo(24.15);
    assertThat(dbg.summary().maxCurrentA()).isEqualTo(16.4);
    assertThat(dbg.summary().minHdop()).isEqualTo(0.65);
    assertThat(dbg.summary().maxVibrationZ()).isEqualTo(42.1);
    assertThat(dbg.summary().totalClipping()).isEqualTo(2L);
    assertThat(dbg.summary().maxCompassVariance()).isEqualTo(0.61);
    assertThat(dbg.summary().ch1Min()).isEqualTo(1480);
    assertThat(dbg.summary().minBoardVoltageV()).isEqualTo(4.40);
    assertThat(dbg.summary().minRadioTxBuf()).isEqualTo(25);
    assertThat(dbg.summary().maxRadioRxErrors()).isEqualTo(3);
    assertThat(dbg.samples()).hasSize(1);
    assertThat(dbg.samples().get(0).rollDeg()).isEqualTo(-5.2);
    assertThat(dbg.samples().get(0).servo1()).isEqualTo(1000);
    assertThat(dbg.samples().get(0).servo3()).isEqualTo(1320);
    assertThat(dbg.samples().get(0).boardVoltageV()).isEqualTo(4.40);
    assertThat(dbg.samples().get(0).radioRssi()).isEqualTo(190);
    assertThat(dbg.samples().get(0).radioTxBuf()).isEqualTo(25);
    assertThat(dbg.samples().get(0).ekfVelocityVariance()).isEqualTo(0.03);
    assertThat(dbg.events())
        .extracting(SmartDroneHubPort.FlightDebugEvent::message)
        .contains(
            "EKF3 IMU0 mag yaw error",
            "Flight mode -> LOITER",
            "Motors ARMED",
            "5V FC board rail voltage drop (4.40 V)",
            "Radio packet errors increased (rxerrors=3)",
            "High vibration detected (X=14.5, Y=18.2, Z=42.1 m/s^2)",
            "High EKF compass variance (0.610)",
            "IMU accelerometer clipping detected (total=2)");
  }

  @Test
  void deserializesLegacyFlightDebugLogJsonMissingExtendedFields() throws Exception {
    String legacyJson =
        """
        {
          "bridgeSource": "COM5",
          "framesIngested": 10,
          "summary": {
            "minVoltageV": 24.0,
            "maxCurrentA": 12.0,
            "minHdop": 0.6,
            "maxHdop": 0.8,
            "maxVibrationX": 5.0,
            "maxVibrationY": 6.0,
            "maxVibrationZ": 7.0,
            "totalClipping": 0,
            "maxCompassVariance": 0.1,
            "maxPosHorizVariance": 0.05,
            "ch1Min": 1490,
            "ch1Max": 1510,
            "ch2Min": 1495,
            "ch2Max": 1505
          },
          "events": [],
          "samples": [
            {
              "recordedAt": "2026-12-10T06:00:00Z",
              "flightMode": "LOITER",
              "armed": true,
              "batteryVoltageV": 24.0,
              "batteryCurrentA": 12.0,
              "batteryPercent": 90,
              "gpsFixType": 3,
              "satellitesVisible": 18,
              "hdop": 0.6,
              "rollDeg": 0.0,
              "pitchDeg": 0.0,
              "yawDeg": 90.0,
              "rcCh1": 1500,
              "rcCh2": 1500,
              "rcCh3": 1500,
              "rcCh4": 1500,
              "rcCh5": 1000,
              "rcCh8": 1000,
              "rcRssi": 95,
              "servo3": 1300,
              "servo4": 1300,
              "servo5": 1300,
              "servo6": 1300,
              "vibrationX": 5.0,
              "vibrationY": 6.0,
              "vibrationZ": 7.0,
              "clippingTotal": 0,
              "ekfCompassVariance": 0.1,
              "ekfPosHorizVariance": 0.05,
              "ekfPosVertVariance": 0.04
            }
          ]
        }
        """;
    SmartDroneHubPort.FlightDebugLog decoded =
        objectMapper.readValue(legacyJson, SmartDroneHubPort.FlightDebugLog.class);
    assertThat(decoded.summary().minVoltageV()).isEqualTo(24.0);
    assertThat(decoded.summary().minBoardVoltageV()).isNull();
    assertThat(decoded.samples()).hasSize(1);
    assertThat(decoded.samples().get(0).servo1()).isNull();
    assertThat(decoded.samples().get(0).radioRssi()).isNull();
  }

  private static WebSocketSession mockSession(String id, UUID inspectionId, UUID slotId)
      throws Exception {
    WebSocketSession ws = mock(WebSocketSession.class);
    when(ws.getId()).thenReturn(id);
    when(ws.isOpen()).thenReturn(true);
    when(ws.getAttributes())
        .thenReturn(
            new HashMap<>(
                Map.of(
                    TelemetryHandshakeInterceptor.ATTR_INSPECTION_ID,
                    inspectionId,
                    TelemetryHandshakeInterceptor.ATTR_FIELD_SESSION_ID,
                    slotId)));
    return ws;
  }

  private static String captureLastSentText(WebSocketSession ws) throws Exception {
    var captor = org.mockito.ArgumentCaptor.forClass(TextMessage.class);
    verify(ws, org.mockito.Mockito.atLeastOnce()).sendMessage(captor.capture());
    List<TextMessage> sent = captor.getAllValues();
    return sent.get(sent.size() - 1).getPayload();
  }
}
