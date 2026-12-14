package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.FlightAirspaceViolation;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.events.AirspaceProximityAlertEvent;
import com.smartdroneinspection.inspections.events.TelemetryUpdatedEvent;
import com.smartdroneinspection.inspections.repository.FieldSessionFlightRepository;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.FlightAirspaceViolationRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.shared.api.AirspaceZoneAdvisor;
import com.smartdroneinspection.shared.api.PlatformAuditPort;
import com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

class FlightAirspaceMonitorServiceTest {

  private AirspaceZoneAdvisor advisor;
  private FlightAirspaceViolationRepository violations;
  private InspectionRepository inspections;
  private FieldSessionRepository sessions;
  private UserAccess userAccess;
  private PlatformAuditPort audit;
  private ApplicationEventPublisher eventPublisher;
  private FlightAirspaceMonitorService service;

  private final UUID inspectionId = UUID.randomUUID();
  private final UUID sessionId = UUID.randomUUID();
  private final UUID inspectorId = UUID.randomUUID();
  private final UUID droneId = UUID.randomUUID();
  private final UUID ownerCustomerId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    advisor = mock(AirspaceZoneAdvisor.class);
    violations = mock(FlightAirspaceViolationRepository.class);
    inspections = mock(InspectionRepository.class);
    sessions = mock(FieldSessionRepository.class);
    userAccess = mock(UserAccess.class);
    audit = mock(PlatformAuditPort.class);
    eventPublisher = mock(ApplicationEventPublisher.class);
    service =
        new FlightAirspaceMonitorService(
            advisor, violations, inspections, sessions, userAccess, audit, eventPublisher);

    Inspection inspection = mock(Inspection.class);
    when(inspection.getId()).thenReturn(inspectionId);
    when(inspection.getInspectorId()).thenReturn(inspectorId);
    when(inspection.getDroneId()).thenReturn(droneId);
    when(inspection.getOwnerCustomerId()).thenReturn(ownerCustomerId);
    FieldSession session = new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now());
    ReflectionTestUtils.setField(session, "id", sessionId);

    when(inspections.findById(inspectionId)).thenReturn(Optional.of(inspection));
    when(sessions.findByIdAndInspectionId(sessionId, inspectionId))
        .thenReturn(Optional.of(session));
    when(violations.saveAndFlush(any(FlightAirspaceViolation.class)))
        .thenAnswer(inv -> inv.getArgument(0));
  }

  @Test
  void onTelemetryFrame_recordsOncePerEntrySuppressesStayAndJitterAndRecordsReentryAfterExit() {
    BigDecimal insideLat = new BigDecimal("10.850500");
    BigDecimal insideLon = new BigDecimal("106.651900");
    BigDecimal outsideLat = new BigDecimal("10.860500");
    BigDecimal outsideLon = new BigDecimal("106.661900");

    var insideBreach =
        new AirspaceZoneAdvisor.AirspaceProximityAssessment(
            true,
            true,
            false,
            0.0,
            "VN-NFZ-SGN-TSN-CORE",
            "Tan Son Nhat Core",
            "NO_FLY_ZONE",
            "CAAV");
    var outsideClear =
        new AirspaceZoneAdvisor.AirspaceProximityAssessment(
            false, false, false, 500.0, null, null, null, null);
    when(advisor.evaluateTelemetryPoint(insideLat, insideLon, 50.0)).thenReturn(insideBreach);
    when(advisor.evaluateTelemetryPoint(outsideLat, outsideLon, 50.0)).thenReturn(outsideClear);

    Instant t0 = Instant.parse("2026-12-06T10:00:00Z");
    // Entry #1 -> recorded
    service.onTelemetryFrame(inspectionId, sessionId, insideLat, insideLon, 25.0, t0);
    // Staying continuously inside for > 10 minutes -> must NOT record 42 times
    for (int sec = 15; sec <= 630; sec += 15) {
      service.onTelemetryFrame(
          inspectionId, sessionId, insideLat, insideLon, 25.0, t0.plusSeconds(sec));
    }
    // Brief GPS jitter outside (2s) and back inside within 15s cooldown -> absorbed, no duplicate
    service.onTelemetryFrame(
        inspectionId, sessionId, outsideLat, outsideLon, 25.0, t0.plusSeconds(632));
    service.onTelemetryFrame(
        inspectionId, sessionId, insideLat, insideLon, 25.0, t0.plusSeconds(635));
    service.onTelemetryFrame(
        inspectionId, sessionId, insideLat, insideLon, 25.0, t0.plusSeconds(660));

    // Genuine exit (> 15s outside) then later re-entry -> records Entry #2
    service.onTelemetryFrame(
        inspectionId, sessionId, outsideLat, outsideLon, 25.0, t0.plusSeconds(665));
    service.onTelemetryFrame(
        inspectionId, sessionId, insideLat, insideLon, 25.0, t0.plusSeconds(685));

    verify(violations, times(2)).saveAndFlush(any(FlightAirspaceViolation.class));
    verify(audit, times(2))
        .recordPlatformAction(
            eq(inspectorId),
            eq("FIELD_SESSION"),
            eq(sessionId),
            eq("AIRSPACE_GEOFENCE_ALERT"),
            eq("BREACH"),
            any());
    verify(eventPublisher, times(2)).publishEvent(any(AirspaceProximityAlertEvent.class));
  }

  @Test
  void evaluateImportedFlightTrace_suppressesContinuousStayAndDowngradeNoise() {
    BigDecimal bufferLat = new BigDecimal("10.819200");
    BigDecimal bufferLon = new BigDecimal("106.651900");
    BigDecimal coreLat = new BigDecimal("10.818800");
    BigDecimal coreLon = new BigDecimal("106.651900");

    when(advisor.evaluateTelemetryPoint(bufferLat, bufferLon, 50.0))
        .thenReturn(
            new AirspaceZoneAdvisor.AirspaceProximityAssessment(
                false,
                true,
                false,
                20.0,
                "VN-NFZ-SGN-TSN-CORE",
                "Tan Son Nhat Core",
                "NO_FLY_ZONE",
                "CAAV"));
    when(advisor.evaluateTelemetryPoint(coreLat, coreLon, 50.0))
        .thenReturn(
            new AirspaceZoneAdvisor.AirspaceProximityAssessment(
                true,
                true,
                false,
                0.0,
                "VN-NFZ-SGN-TSN-CORE",
                "Tan Son Nhat Core",
                "NO_FLY_ZONE",
                "CAAV"));

    Instant t0 = Instant.parse("2026-12-06T10:00:00Z");
    List<SmartDroneHubPort.FlightTracePoint> trace =
        List.of(
            new SmartDroneHubPort.FlightTracePoint(
                10.819200, 106.651900, 30.0, 2.0, 90.0, 80, "AUTO", 1, t0),
            new SmartDroneHubPort.FlightTracePoint(
                10.818800, 106.651900, 30.0, 2.0, 90.0, 79, "AUTO", 2, t0.plusSeconds(20)),
            new SmartDroneHubPort.FlightTracePoint(
                10.818800, 106.651900, 30.0, 0.0, 90.0, 78, "LOITER", 3, t0.plusSeconds(120)),
            new SmartDroneHubPort.FlightTracePoint(
                10.818800, 106.651900, 30.0, 0.0, 90.0, 77, "LOITER", 4, t0.plusSeconds(300)),
            new SmartDroneHubPort.FlightTracePoint(
                10.819200, 106.651900, 30.0, 2.0, 270.0, 76, "AUTO", 5, t0.plusSeconds(320)));

    var results =
        service.evaluateImportedFlightTrace(inspectionId, sessionId, UUID.randomUUID(), trace);

    assertThat(results)
        .extracting(r -> r.violationSeverity())
        .containsExactly("PROXIMITY_50M", "NO_FLY_BREACH");
  }

  @Test
  void evaluateImportedFlightTrace_detectsNoFlyBreach() {
    BigDecimal lat = new BigDecimal("10.818800");
    BigDecimal lon = new BigDecimal("106.651900");
    when(advisor.evaluateTelemetryPoint(lat, lon, 50.0))
        .thenReturn(
            new AirspaceZoneAdvisor.AirspaceProximityAssessment(
                true,
                true,
                false,
                0.0,
                "VN-NFZ-SGN-TSN-CORE",
                "Tan Son Nhat Core",
                "NO_FLY_ZONE",
                "CAAV"));

    List<SmartDroneHubPort.FlightTracePoint> trace =
        List.of(
            new SmartDroneHubPort.FlightTracePoint(
                10.818800, 106.651900, 30.0, 2.0, 90.0, 80, "AUTO", 1, Instant.now()));

    var results = service.evaluateImportedFlightTrace(inspectionId, sessionId, null, trace);

    assertThat(results)
        .singleElement()
        .satisfies(
            v -> {
              assertThat(v.violationSeverity()).isEqualTo("NO_FLY_BREACH");
              assertThat(v.detectionSource()).isEqualTo("IMPORTED_LOG");
            });
    verify(audit)
        .recordPlatformAction(
            eq(inspectorId),
            eq("FIELD_SESSION"),
            eq(sessionId),
            eq("AIRSPACE_GEOFENCE_ALERT"),
            eq("BREACH"),
            any());
  }

  @Test
  void listsAndAcknowledgesViolationsForAuthorizedInspectorAndRejectsStrangers() {
    when(userAccess.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(inspectorId, Set.of(Roles.INSPECTOR), "Insp")));
    FlightAirspaceViolation v =
        new FlightAirspaceViolation(
            inspectionId,
            sessionId,
            null,
            inspectorId,
            droneId,
            "Z-1",
            "Zone 1",
            "RESTRICTED_ZONE",
            "RESTRICTED_ENTRY",
            BigDecimal.ZERO,
            new BigDecimal("10.77"),
            new BigDecimal("106.70"),
            new BigDecimal("20.00"),
            "LIVE_TELEMETRY",
            Instant.now());
    UUID vId = UUID.randomUUID();
    ReflectionTestUtils.setField(v, "id", vId);
    when(violations.findByFieldSessionIdOrderByDetectedAtDesc(sessionId)).thenReturn(List.of(v));
    when(violations.findById(vId)).thenReturn(Optional.of(v));

    assertThat(service.listViolations(inspectorId, inspectionId, sessionId)).hasSize(1);
    var ack1 = service.acknowledgeViolation(inspectorId, inspectionId, sessionId, vId);
    assertThat(ack1.acknowledgedByUserId()).isEqualTo(inspectorId);
    // Second acknowledge skips repeat save
    var ack2 = service.acknowledgeViolation(inspectorId, inspectionId, sessionId, vId);
    assertThat(ack2.acknowledgedAt()).isNotNull();
    verify(violations, times(1)).saveAndFlush(v);

    UUID stranger = UUID.randomUUID();
    when(userAccess.findActiveUser(stranger))
        .thenReturn(Optional.of(new UserAccess.ActiveUser(stranger, Set.of(Roles.CUSTOMER), "C")));
    assertThatThrownBy(() -> service.listViolations(stranger, inspectionId, sessionId))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(
            () ->
                service.acknowledgeViolation(
                    inspectorId, inspectionId, sessionId, UUID.randomUUID()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void recordsRestrictedZoneEntryAndHandlesNullInputsCleanly() {
    service.onTelemetryFrame(null, sessionId, BigDecimal.ONE, BigDecimal.ONE, null, null);
    assertThat(service.evaluateImportedFlightTrace(inspectionId, sessionId, null, List.of()))
        .isEmpty();

    BigDecimal lat = new BigDecimal("10.770000");
    BigDecimal lon = new BigDecimal("106.700000");
    when(advisor.evaluateTelemetryPoint(lat, lon, 50.0))
        .thenReturn(
            new AirspaceZoneAdvisor.AirspaceProximityAssessment(
                false, false, true, 120.0, "Z-RES", "Restricted", "RESTRICTED_ZONE", "CAAV"));

    var res =
        service.evaluateImportedFlightTrace(
            inspectionId,
            sessionId,
            UUID.randomUUID(),
            List.of(
                new SmartDroneHubPort.FlightTracePoint(
                    10.77, 106.70, 25.0, 1.5, 0.0, 90, "AUTO", 1, null)));
    assertThat(res)
        .singleElement()
        .satisfies(r -> assertThat(r.violationSeverity()).isEqualTo("RESTRICTED_ENTRY"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void onLiveTelemetry_respectsAdminProximityBufferAndEmitsRealtimeTelemetryEvent() {
    ObjectProvider<FieldSessionFlightRepository> flightsProvider = mock(ObjectProvider.class);
    ObjectProvider<PlatformOperationsPolicyPort> policyProvider = mock(ObjectProvider.class);
    when(policyProvider.getIfAvailable())
        .thenReturn(
            new PlatformOperationsPolicyPort() {
              @Override
              public int getAssignmentAcceptanceTimeoutHours() {
                return 24;
              }

              @Override
              public int getServiceRequestLeadDays() {
                return 20;
              }

              @Override
              public int getApiRequestTimeoutSeconds() {
                return 120;
              }

              @Override
              public int getGeofenceProximityBufferMeters() {
                return 120;
              }
            });
    service.setOptionalPorts(flightsProvider, policyProvider);

    BigDecimal lat = new BigDecimal("10.851000");
    BigDecimal lon = new BigDecimal("106.651900");
    var customAssessment =
        new AirspaceZoneAdvisor.AirspaceProximityAssessment(
            false,
            true,
            false,
            95.0,
            "BQP-CB-1",
            "BQP No-Fly",
            "NO_FLY_ZONE",
            "Ministry of Defense");
    when(advisor.evaluateTelemetryPoint(lat, lon, 120.0)).thenReturn(customAssessment);

    var frame =
        new SmartDroneHubPort.Telemetry(
            inspectionId,
            sessionId,
            "IN_FLIGHT",
            "MISSION_PLANNER_MAVLINK",
            true,
            "CONNECTED",
            Instant.parse("2026-12-07T08:00:00Z"),
            lat,
            lon,
            25.0,
            3.2,
            180.0,
            88,
            3,
            14,
            "GUIDED",
            true,
            2,
            42.5);

    service.onLiveTelemetry(frame);

    verify(advisor).evaluateTelemetryPoint(lat, lon, 120.0);
    verify(violations).saveAndFlush(any(FlightAirspaceViolation.class));
    verify(eventPublisher).publishEvent(any(AirspaceProximityAlertEvent.class));
    verify(eventPublisher)
        .publishEvent(
            new TelemetryUpdatedEvent(
                inspectionId,
                sessionId,
                null,
                "IN_FLIGHT",
                "MISSION_PLANNER_MAVLINK",
                true,
                "CONNECTED",
                Instant.parse("2026-12-07T08:00:00Z"),
                lat,
                lon,
                25.0,
                3.2,
                180.0,
                88,
                3,
                14,
                "GUIDED",
                true,
                2,
                42.5,
                customAssessment,
                120));
  }
}
