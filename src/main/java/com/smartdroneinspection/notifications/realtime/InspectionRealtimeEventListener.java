package com.smartdroneinspection.notifications.realtime;

import com.smartdroneinspection.contracts.events.CustomerReportAcceptedEvent;
import com.smartdroneinspection.contracts.events.InspectorPayoutSettledEvent;
import com.smartdroneinspection.contracts.events.PaymentSettledEvent;
import com.smartdroneinspection.inspections.events.AirspaceProximityAlertEvent;
import com.smartdroneinspection.inspections.events.ReportPublishedEvent;
import com.smartdroneinspection.inspections.events.ReportReturnedEvent;
import com.smartdroneinspection.inspections.events.ReportSubmittedEvent;
import com.smartdroneinspection.inspections.events.TelemetryUpdatedEvent;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Bridges committed domain transitions onto the real-time WebSocket hub so Customer and Manager
 * workspaces refresh immediately without polling wait or manual page reloads.
 */
@Component
public class InspectionRealtimeEventListener {

  private final InspectionRealtimeWebSocketHandler hub;

  public InspectionRealtimeEventListener(InspectionRealtimeWebSocketHandler hub) {
    this.hub = hub;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onCustomerReportAccepted(CustomerReportAcceptedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    if (event.paymentDueAt() != null) {
      details.put("paymentDueAt", event.paymentDueAt().toString());
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_ACCEPTED", details);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onPaymentSettled(PaymentSettledEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    if (event.paymentMethod() != null) {
      details.put("paymentMethod", event.paymentMethod());
    }
    if (event.paymentReference() != null) {
      details.put("paymentReference", event.paymentReference());
    }
    if (event.amount() != null) {
      details.put("amount", event.amount());
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "PAYMENT_SETTLED", details);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onInspectorPayoutSettled(InspectorPayoutSettledEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    if (event.payoutMethod() != null) {
      details.put("payoutMethod", event.payoutMethod());
    }
    if (event.payoutReference() != null) {
      details.put("payoutReference", event.payoutReference());
    }
    if (event.netPayoutAmount() != null) {
      details.put("netPayoutAmount", event.netPayoutAmount());
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "PAYOUT_SETTLED", details);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onReportPublished(ReportPublishedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_PUBLISHED", Map.of());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onReportSubmitted(ReportSubmittedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_SUBMITTED", Map.of());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onReportReturned(ReportReturnedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_RETURNED", Map.of());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onAirspaceProximityAlert(AirspaceProximityAlertEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("violationId", event.violationId() != null ? event.violationId().toString() : "");
    details.put(
        "fieldSessionId", event.fieldSessionId() != null ? event.fieldSessionId().toString() : "");
    details.put("zoneCode", event.zoneCode());
    details.put("zoneName", event.zoneName());
    details.put("zoneType", event.zoneType());
    details.put("violationSeverity", event.violationSeverity());
    details.put("distanceToZoneMeters", event.distanceToZoneMeters());
    details.put("latitude", event.latitude());
    details.put("longitude", event.longitude());
    if (event.altitudeMeters() != null) {
      details.put("altitudeMeters", event.altitudeMeters());
    }
    details.put("detectionSource", event.detectionSource());
    if (event.detectedAt() != null) {
      details.put("detectedAt", event.detectedAt().toString());
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "AIRSPACE_PROXIMITY_ALERT", details);
  }

  @EventListener
  public void onTelemetryUpdated(TelemetryUpdatedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    if (event.fieldSessionId() != null) {
      details.put("fieldSessionId", event.fieldSessionId().toString());
    }
    if (event.flightId() != null) {
      details.put("flightId", event.flightId().toString());
    }
    details.put("missionState", event.missionState());
    details.put("telemetrySource", event.telemetrySource());
    details.put("connected", event.connected());
    details.put("signalState", event.signalState());
    if (event.lastUpdateAt() != null) {
      details.put("lastUpdateAt", event.lastUpdateAt().toString());
    }
    details.put("latitude", event.latitude());
    details.put("longitude", event.longitude());
    details.put("altitudeMeters", event.altitudeMeters());
    details.put("groundSpeedMps", event.groundSpeedMps());
    details.put("headingDeg", event.headingDeg());
    details.put("batteryPercent", event.batteryPercent());
    details.put("gpsFixType", event.gpsFixType());
    details.put("satellitesVisible", event.satellitesVisible());
    details.put("flightMode", event.flightMode());
    details.put("armed", event.armed());
    details.put("currentWaypoint", event.currentWaypoint());
    details.put("distanceFlownMeters", event.distanceFlownMeters());
    details.put("geofenceProximityBufferMeters", event.geofenceProximityBufferMeters());
    if (event.airspaceProximity() != null) {
      AirspaceZoneAdvisor.AirspaceProximityAssessment prox = event.airspaceProximity();
      Map<String, Object> proxMap = new LinkedHashMap<>();
      proxMap.put("insideNoFlyZone", prox.insideNoFlyZone());
      proxMap.put("withinBuffer", prox.withinBuffer());
      proxMap.put("insideRestrictedZone", prox.insideRestrictedZone());
      proxMap.put("distanceToNearestNoFlyMeters", prox.distanceToNearestNoFlyMeters());
      proxMap.put("zoneCode", prox.zoneCode());
      proxMap.put("zoneName", prox.zoneName());
      proxMap.put("zoneType", prox.zoneType());
      proxMap.put("authority", prox.authority());
      details.put("airspaceProximity", proxMap);
    }
    hub.broadcastInspectionTelemetry(event.inspectionId(), details);
  }
}
