package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.inspections.api.dto.request.CreateFieldSessionFlightRequest;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.FieldSessionFlight;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.enums.FlightPermitVerificationStatus;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.repository.FieldSessionFlightRepository;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.users.UserAccess;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MultiFlightSessionServiceTest {

  private final UUID actorId = UUID.randomUUID();
  private final UUID inspectionId = UUID.randomUUID();
  private final UUID sessionId = UUID.randomUUID();
  private final UUID assetId = UUID.randomUUID();

  private final InspectionRepository inspections = mock(InspectionRepository.class);
  private final FieldSessionRepository sessions = mock(FieldSessionRepository.class);
  private final FieldSessionFlightRepository flights = mock(FieldSessionFlightRepository.class);
  private final AssetRepository assets = mock(AssetRepository.class);
  private final UserAccess userAccess = mock(UserAccess.class);
  private final SmartDroneHubPort hub = mock(SmartDroneHubPort.class);

  private FieldSession session;
  private InspectionDroneHubService service;

  @BeforeEach
  void setUp() {
    session =
        new FieldSession(
            inspectionId, FieldSession.IN_PROGRESS, Instant.parse("2026-11-23T08:00:00Z"));
    // Assign deterministic session ID reflection for test double
    try {
      var field = FieldSession.class.getDeclaredField("id");
      field.setAccessible(true);
      field.set(session, sessionId);
    } catch (ReflectiveOperationException ignored) {
    }
    service =
        new InspectionDroneHubService(
            inspections,
            sessions,
            assets,
            userAccess,
            hub,
            null,
            new FlightLogParser(),
            flights,
            null);
    when(userAccess.findActiveUser(actorId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(actorId, Set.of(Roles.INSPECTOR), "Inspector")));
    Inspection inspection = mock(Inspection.class);
    when(inspections.findAssignedByInspector(inspectionId, actorId))
        .thenReturn(Optional.of(inspection));
    when(inspection.getId()).thenReturn(inspectionId);
    when(inspection.getStatus()).thenReturn(InspectionStatus.IN_PROGRESS);
    when(inspection.hasFlightPermit()).thenReturn(true);
    when(inspection.getFlightPermitVerificationStatus())
        .thenReturn(FlightPermitVerificationStatus.APPROVED);
    when(inspection.getAssetId()).thenReturn(assetId);
    when(inspection.getOwnerCustomerId()).thenReturn(actorId);
    when(sessions.findByIdAndInspectionId(sessionId, inspectionId))
        .thenReturn(Optional.of(session));
    Asset asset = mock(Asset.class);
    when(asset.getLatitude()).thenReturn(new BigDecimal("10.7717"));
    when(asset.getLongitude()).thenReturn(new BigDecimal("106.7044"));
    when(assets.findByIdAndOwnerCustomerId(assetId, actorId)).thenReturn(Optional.of(asset));
  }

  @Test
  void createsSequentialMultiDayFlightsWithoutOverwritingEarlierSorties() {
    UUID flight1Id = UUID.randomUUID();
    UUID flight2Id = UUID.randomUUID();
    FieldSessionFlight f1 =
        new FieldSessionFlight(
            sessionId, inspectionId, 1, LocalDate.of(2026, 11, 23), "Morning East Wing");
    FieldSessionFlight f2 =
        new FieldSessionFlight(
            sessionId, inspectionId, 2, LocalDate.of(2026, 11, 24), "Day 2 Roof Thermal");
    setFlightId(f1, flight1Id);
    setFlightId(f2, flight2Id);

    when(flights.findTopByFieldSessionIdOrderByFlightNumberDesc(sessionId))
        .thenReturn(Optional.empty())
        .thenReturn(Optional.of(f1));
    AtomicInteger saves = new AtomicInteger();
    when(flights.saveAndFlush(any(FieldSessionFlight.class)))
        .thenAnswer(
            inv -> {
              FieldSessionFlight arg = inv.getArgument(0);
              if (arg.getId() == null) {
                setFlightId(arg, saves.incrementAndGet() == 1 ? flight1Id : flight2Id);
              }
              return arg;
            });

    Instant beforeRecording = Instant.now();
    var created1 =
        service.createFlight(
            actorId,
            inspectionId,
            sessionId,
            new CreateFieldSessionFlightRequest("Morning East Wing", LocalDate.of(2026, 11, 23)));
    var created2 =
        service.createFlight(
            actorId,
            inspectionId,
            sessionId,
            new CreateFieldSessionFlightRequest("Day 2 Roof Thermal", LocalDate.of(2026, 11, 24)));

    assertThat(created1.flightNumber()).isEqualTo(1);
    assertThat(created2.flightNumber()).isEqualTo(2);
    assertThat(created2.flightDate()).isEqualTo(LocalDate.of(2026, 11, 24));
    assertThat(created2.createdAt()).isBetween(beforeRecording, Instant.now());
    assertThat(created2.startedAt()).isNull();

    when(flights.findByIdAndFieldSessionIdAndInspectionId(flight2Id, sessionId, inspectionId))
        .thenReturn(Optional.of(f2));
    String csv =
        """
        timestamp,latitude,longitude,altitude
        2026-11-24T08:00:00Z,10.7717,106.7044,30
        2026-11-24T08:05:00Z,10.7720,106.7048,45
        """;
    var report =
        service.importFlightLog(
            actorId,
            inspectionId,
            sessionId,
            flight2Id,
            "day2-roof.csv",
            new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
            LocalDate.of(2026, 11, 24),
            "Day 2 Roof Thermal");

    assertThat(report.fieldSessionId()).isEqualTo(flight2Id);
    assertThat(report.durationSeconds()).isEqualTo(300);
    assertThat(f2.getFlightDate()).isEqualTo(LocalDate.of(2026, 11, 24));
    assertThat(f1.hasPersistedReport()).isFalse();
  }

  @Test
  void deleteFlightClearsOrResyncsSessionTelemetryFromRemainingFlights() {
    UUID flight1Id = UUID.randomUUID();
    UUID flight2Id = UUID.randomUUID();
    FieldSessionFlight f1 =
        new FieldSessionFlight(sessionId, inspectionId, 1, LocalDate.of(2026, 11, 23), "Flight #1");
    FieldSessionFlight f2 =
        new FieldSessionFlight(sessionId, inspectionId, 2, LocalDate.of(2026, 11, 23), "Flight #2");
    setFlightId(f1, flight1Id);
    setFlightId(f2, flight2Id);

    f1.recordReport(
        "SIMULATION",
        Instant.parse("2026-11-23T08:00:00Z"),
        Instant.parse("2026-11-23T08:05:00Z"),
        300,
        420.0,
        45.0,
        98,
        74,
        "LANDED",
        "First flight",
        "[]");
    session.recordFlightReport(
        "SIMULATION", 300, 420.0, 45.0, 98, 74, "LANDED", "First flight", "[]");
    assertThat(session.hasFlightReport()).isTrue();

    // Delete Flight 1 while Flight 2 has no report -> session report is cleared.
    when(flights.findByIdAndFieldSessionIdAndInspectionId(flight1Id, sessionId, inspectionId))
        .thenReturn(Optional.of(f1));
    when(flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId))
        .thenReturn(java.util.List.of(f2));

    service.deleteFlight(actorId, inspectionId, sessionId, flight1Id);

    assertThat(session.hasFlightReport()).isFalse();
    assertThat(session.getTelemetrySource()).isNull();

    // If Flight 2 DOES have a report and Flight 1 is deleted, session stays synced with Flight 2.
    f2.recordReport(
        "MANUAL_DECLARATION",
        null,
        null,
        180,
        null,
        35.0,
        null,
        null,
        "UNKNOWN",
        "Manual second flight",
        "[]");
    session.recordFlightReport(
        "SIMULATION", 300, 420.0, 45.0, 98, 74, "LANDED", "First flight", "[]");
    when(flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId))
        .thenReturn(java.util.List.of(f2));

    service.deleteFlight(actorId, inspectionId, sessionId, flight1Id);

    assertThat(session.hasFlightReport()).isTrue();
    assertThat(session.getTelemetrySource()).isEqualTo("MANUAL_DECLARATION");
    assertThat(session.getFlightDurationSeconds()).isEqualTo(180);
    verify(hub, org.mockito.Mockito.times(2)).clearMission(inspectionId, flight1Id);
    verify(hub, never()).clearMission(inspectionId, sessionId);

    when(flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId))
        .thenReturn(java.util.List.of());
    service.deleteFlight(actorId, inspectionId, sessionId, flight1Id);
    verify(hub).clearMission(inspectionId, sessionId);
  }

  @Test
  void startReleasesUnrecordedSiblingFlightSlotsBeforeCreatingMission() {
    UUID flight1Id = UUID.randomUUID();
    UUID flight2Id = UUID.randomUUID();
    UUID flight3Id = UUID.randomUUID();
    FieldSessionFlight recorded =
        new FieldSessionFlight(sessionId, inspectionId, 1, LocalDate.of(2026, 11, 23), "Flight #1");
    recorded.recordReport(
        "MISSION_PLANNER_MAVLINK",
        Instant.parse("2026-11-23T08:00:00Z"),
        Instant.parse("2026-11-23T08:05:00Z"),
        300,
        420.0,
        45.0,
        98,
        74,
        "READY",
        "Done",
        "[]");
    FieldSessionFlight idleSibling =
        new FieldSessionFlight(sessionId, inspectionId, 2, LocalDate.of(2026, 11, 23), "Flight #2");
    FieldSessionFlight thirdRecorded =
        new FieldSessionFlight(sessionId, inspectionId, 3, LocalDate.of(2026, 11, 23), "Flight #3");
    thirdRecorded.recordReport(
        "IMPORTED_LOG_CSV", null, null, 120, 100.0, 25.0, null, null, "UNKNOWN", "Imported", "[]");
    setFlightId(recorded, flight1Id);
    setFlightId(idleSibling, flight2Id);
    setFlightId(thirdRecorded, flight3Id);

    when(flights.findByIdAndFieldSessionIdAndInspectionId(flight1Id, sessionId, inspectionId))
        .thenReturn(Optional.of(recorded));
    when(flights.findByFieldSessionIdOrderByFlightNumberAsc(sessionId))
        .thenReturn(java.util.List.of(recorded, idleSibling, thirdRecorded));
    SmartDroneHubPort.Mission mission = mock(SmartDroneHubPort.Mission.class);
    when(hub.createMission(any())).thenReturn(mission);

    service.start(actorId, inspectionId, sessionId, "AUTO", flight1Id);

    verify(hub).clearMission(inspectionId, flight2Id);
    verify(hub, never()).clearMission(inspectionId, flight1Id);
    verify(hub, never()).clearMission(inspectionId, flight3Id);
    verify(hub).createMission(any());
  }

  @Test
  void continuesFlightNumberingAcrossReportedFlightsAndIgnoresEmptyAbortedStubs() {
    UUID prevReportedSessionId = UUID.randomUUID();
    UUID prevEmptyAbortedSessionId = UUID.randomUUID();
    UUID newFlightId = UUID.randomUUID();

    FieldSessionFlight prev1 =
        new FieldSessionFlight(
            prevReportedSessionId, inspectionId, 1, LocalDate.of(2026, 12, 7), null);
    prev1.recordReport(
        "MISSION_PLANNER_MAVLINK",
        Instant.parse("2026-12-07T08:00:00Z"),
        Instant.parse("2026-12-07T08:05:00Z"),
        300,
        250.0,
        40.0,
        95,
        80,
        "LANDED",
        "Flight 1",
        "[]");
    FieldSessionFlight prev2 =
        new FieldSessionFlight(
            prevReportedSessionId, inspectionId, 2, LocalDate.of(2026, 12, 7), null);
    prev2.recordReport(
        "MISSION_PLANNER_MAVLINK",
        Instant.parse("2026-12-07T08:15:00Z"),
        Instant.parse("2026-12-07T08:20:00Z"),
        300,
        280.0,
        42.0,
        92,
        77,
        "LANDED",
        "Flight 2",
        "[]");
    FieldSessionFlight prev3 =
        new FieldSessionFlight(
            prevReportedSessionId, inspectionId, 3, LocalDate.of(2026, 12, 7), null);
    prev3.recordReport(
        "MISSION_PLANNER_MAVLINK",
        Instant.parse("2026-12-07T08:30:00Z"),
        Instant.parse("2026-12-07T08:35:00Z"),
        300,
        290.0,
        44.0,
        90,
        75,
        "LANDED",
        "Flight 3",
        "[]");
    FieldSessionFlight prev4EmptyStub =
        new FieldSessionFlight(
            prevReportedSessionId, inspectionId, 4, LocalDate.of(2026, 12, 7), null);
    FieldSessionFlight abortedSessionEmptyStub =
        new FieldSessionFlight(
            prevEmptyAbortedSessionId, inspectionId, 5, LocalDate.of(2026, 12, 16), null);

    when(flights.findTopByFieldSessionIdOrderByFlightNumberDesc(sessionId))
        .thenReturn(Optional.empty());
    when(flights.findByInspectionIdOrderByFlightDateAscStartedAtAscFlightNumberAsc(inspectionId))
        .thenReturn(
            java.util.List.of(prev1, prev2, prev3, prev4EmptyStub, abortedSessionEmptyStub));
    when(flights.saveAndFlush(any(FieldSessionFlight.class)))
        .thenAnswer(
            inv -> {
              FieldSessionFlight arg = inv.getArgument(0);
              setFlightId(arg, newFlightId);
              return arg;
            });

    int initialNumber =
        InspectionFieldSessionService.resolveNextFlightNumber(flights, inspectionId, sessionId);
    assertThat(initialNumber).isEqualTo(4);

    var created = service.createFlight(actorId, inspectionId, sessionId, null);
    assertThat(created.flightNumber()).isEqualTo(4);
    assertThat(created.flightLabel()).isEqualTo("Flight #4");
  }

  @Test
  void abortFlightRecordsAbortedStateAndKeepsSessionOpen() {
    UUID flight3Id = UUID.randomUUID();
    UUID flight4Id = UUID.randomUUID();
    FieldSessionFlight flight3 =
        new FieldSessionFlight(sessionId, inspectionId, 3, LocalDate.of(2026, 12, 17), null);
    flight3.recordReport(
        "MISSION_PLANNER_MAVLINK",
        Instant.parse("2026-12-17T08:00:00Z"),
        Instant.parse("2026-12-17T08:05:00Z"),
        300,
        240.0,
        40.0,
        95,
        80,
        "LANDED",
        "Flight 3 completed",
        "[]");
    FieldSessionFlight flight4 =
        new FieldSessionFlight(sessionId, inspectionId, 4, LocalDate.of(2026, 12, 17), null);
    setFlightId(flight3, flight3Id);
    setFlightId(flight4, flight4Id);

    when(flights.findByIdAndFieldSessionIdAndInspectionId(flight4Id, sessionId, inspectionId))
        .thenReturn(Optional.of(flight4));
    when(flights.saveAndFlush(any(FieldSessionFlight.class))).thenAnswer(inv -> inv.getArgument(0));

    Instant tStart = Instant.parse("2026-12-17T09:00:00Z");
    Instant tEnd = Instant.parse("2026-12-17T09:01:30Z");
    when(hub.flightReport(eq(inspectionId), eq(flight4Id), any(Instant.class)))
        .thenReturn(
            new SmartDroneHubPort.FlightReport(
                inspectionId,
                flight4Id,
                "MISSION_PLANNER_MAVLINK",
                tStart,
                tEnd,
                90,
                112.5,
                28.0,
                91,
                84,
                "IN_FLIGHT",
                "Recorded from MAVLink stream."));

    var abortedReport =
        service.abortFlight(actorId, inspectionId, sessionId, flight4Id, "Crosswind gust");

    assertThat(abortedReport.fieldSessionId()).isEqualTo(flight4Id);
    assertThat(abortedReport.finalState()).isEqualTo("ABORTED");
    assertThat(abortedReport.telemetrySource()).isEqualTo("MISSION_PLANNER_MAVLINK");
    assertThat(abortedReport.note()).contains("Aborted in flight: Crosswind gust");
    assertThat(flight4.getFlightFinalState()).isEqualTo("ABORTED");
    assertThat(flight4.hasPersistedReport()).isTrue();
    assertThat(flight3.getFlightFinalState()).isEqualTo("LANDED");
    assertThat(session.isOpen()).isTrue();
    assertThat(session.getStatus()).isEqualTo(FieldSession.IN_PROGRESS);
    verify(hub).clearMission(inspectionId, flight4Id);
  }

  @Test
  void abortFlightPersistsManualAbortedSummaryWhenNoTelemetryArrivedYet() {
    UUID flight4Id = UUID.randomUUID();
    FieldSessionFlight flight4 =
        new FieldSessionFlight(sessionId, inspectionId, 4, LocalDate.of(2026, 12, 17), null);
    setFlightId(flight4, flight4Id);

    when(flights.findByIdAndFieldSessionIdAndInspectionId(flight4Id, sessionId, inspectionId))
        .thenReturn(Optional.of(flight4));
    when(flights.saveAndFlush(any(FieldSessionFlight.class))).thenAnswer(inv -> inv.getArgument(0));
    when(hub.flightReport(eq(inspectionId), eq(flight4Id), any(Instant.class)))
        .thenThrow(new IllegalStateException("No hub frames"));

    var abortedReport =
        service.abortFlight(actorId, inspectionId, sessionId, flight4Id, "Compass interference");

    assertThat(abortedReport.finalState()).isEqualTo("ABORTED");
    assertThat(abortedReport.telemetrySource()).isEqualTo("MANUAL_DECLARATION");
    assertThat(abortedReport.note()).isEqualTo("Aborted in flight: Compass interference");
    assertThat(flight4.hasPersistedReport()).isTrue();
    assertThat(session.isOpen()).isTrue();
    verify(hub).clearMission(inspectionId, flight4Id);
  }

  private static void setFlightId(FieldSessionFlight flight, UUID id) {
    try {
      var field = FieldSessionFlight.class.getDeclaredField("id");
      field.setAccessible(true);
      field.set(flight, id);
    } catch (ReflectiveOperationException ignored) {
    }
  }
}
