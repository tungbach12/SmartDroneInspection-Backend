package com.smartdroneinspection.infrastructure.dronehub;

import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import java.time.Instant;
import java.util.UUID;

/**
 * Routes each inspection flight slot either to its dedicated remote Inspector WebSocket telemetry
 * session or to the legacy SmartDroneHub companion HTTP service.
 */
class RoutingSmartDroneHubPort implements SmartDroneHubPort {

  static final String WS_TELEMETRY_PATH = "/api/v1/ws/telemetry";

  private final SmartDroneHubClient legacyClient;
  private final RemoteTelemetrySessionStore remoteStore;
  private final TelemetryBridgeTicketStore ticketStore;

  RoutingSmartDroneHubPort(
      SmartDroneHubClient legacyClient,
      RemoteTelemetrySessionStore remoteStore,
      TelemetryBridgeTicketStore ticketStore) {
    this.legacyClient = legacyClient;
    this.remoteStore = remoteStore;
    this.ticketStore = ticketStore;
  }

  @Override
  public BridgeTicket issueBridgeTicket(UUID actorId, UUID inspectionId, UUID fieldSessionId) {
    remoteStore.prepareSession(inspectionId, fieldSessionId);
    String ticket = ticketStore.issue(actorId, inspectionId, fieldSessionId);
    return new BridgeTicket(
        ticket, (int) TelemetryBridgeTicketStore.TICKET_TTL.toSeconds(), WS_TELEMETRY_PATH);
  }

  @Override
  public Mission createMission(MissionRequest request) {
    remoteStore.clearSession(request.inspectionId(), request.fieldSessionId());
    return legacyClient.createMission(request);
  }

  @Override
  public Telemetry missionTelemetry(UUID inspectionId, UUID fieldSessionId) {
    if (remoteStore.hasSession(inspectionId, fieldSessionId)) {
      return remoteStore.telemetry(inspectionId, fieldSessionId);
    }
    return legacyClient.missionTelemetry(inspectionId, fieldSessionId);
  }

  @Override
  public FlightReport flightReport(UUID inspectionId, UUID fieldSessionId, Instant endedAt) {
    if (remoteStore.hasSession(inspectionId, fieldSessionId)) {
      return remoteStore.flightReport(inspectionId, fieldSessionId, endedAt);
    }
    return legacyClient.flightReport(inspectionId, fieldSessionId, endedAt);
  }

  @Override
  public CapturedMedia missionRecording(UUID inspectionId, UUID fieldSessionId) {
    return legacyClient.missionRecording(inspectionId, fieldSessionId);
  }

  @Override
  public CapturedMedia captureSnapshot(UUID inspectionId, UUID fieldSessionId) {
    return legacyClient.captureSnapshot(inspectionId, fieldSessionId);
  }

  @Override
  public void clearMission(UUID inspectionId, UUID fieldSessionId) {
    remoteStore.clearSession(inspectionId, fieldSessionId);
    legacyClient.clearMission(inspectionId, fieldSessionId);
  }
}
