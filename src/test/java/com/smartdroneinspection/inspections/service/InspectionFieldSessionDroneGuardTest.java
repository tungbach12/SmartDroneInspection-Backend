package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.enums.DroneServiceability;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import com.smartdroneinspection.inspections.events.FieldSessionAbortedEvent;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.inspections.repository.InspectorReliabilityEventRepository;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

class InspectionFieldSessionDroneGuardTest {

  private InspectionRepository inspections;
  private FieldSessionRepository sessions;
  private UserAccess userAccess;
  private EntityManager entityManager;
  private DroneRepository drones;
  private InspectionFieldSessionService service;

  private final UUID ownerCustomerId = UUID.randomUUID();
  private final UUID inspectorId = UUID.randomUUID();
  private final UUID assetId = UUID.randomUUID();
  private final UUID droneId = UUID.randomUUID();
  private final UUID inspectionId = UUID.randomUUID();

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    inspections = mock(InspectionRepository.class);
    sessions = mock(FieldSessionRepository.class);
    userAccess = mock(UserAccess.class);
    entityManager = mock(EntityManager.class);
    drones = mock(DroneRepository.class);

    ObjectProvider<DroneRepository> dronesProvider = mock(ObjectProvider.class);
    when(dronesProvider.getIfAvailable()).thenReturn(drones);

    service =
        new InspectionFieldSessionService(
            inspections, sessions, userAccess, entityManager, null, null, dronesProvider);

    UserAccess.ActiveUser inspector =
        new UserAccess.ActiveUser(
            inspectorId,
            Set.of(Roles.INSPECTOR),
            "Pilot",
            "pilot@org.test",
            "LIC-01",
            "CLASS_B",
            Instant.now().plus(60, ChronoUnit.DAYS),
            "licenses/pilot.pdf");
    when(userAccess.findActiveUser(inspectorId)).thenReturn(Optional.of(inspector));

    Inspection inspection =
        new Inspection(
            ownerCustomerId,
            assetId,
            inspectorId,
            droneId,
            Instant.now().plus(1, ChronoUnit.HOURS),
            Instant.now().plus(3, ChronoUnit.HOURS));
    inspection.recordFlightPermit("permits/permit.pdf", "permit.pdf", Instant.now());
    ReflectionTestUtils.setField(inspection, "id", inspectionId);

    when(inspections.findAssignedByInspectorWithLock(inspectionId, inspectorId))
        .thenReturn(Optional.of(inspection));
    when(sessions.findByInspectionIdOrderByCreatedAtAsc(inspectionId)).thenReturn(List.of());
  }

  @Test
  void startBlocksFieldSessionWhenAssignedDroneIsExpiredOrInactive() {
    Drone expiredDrone =
        Drone.createCustomerOwned(
            ownerCustomerId,
            "SN-01",
            "Mavic 3",
            "DJI",
            "REG-01",
            "key",
            Instant.now().minus(1, ChronoUnit.DAYS));
    ReflectionTestUtils.setField(expiredDrone, "id", droneId);
    when(drones.findById(droneId)).thenReturn(Optional.of(expiredDrone));

    assertThatThrownBy(() -> service.start(inspectorId, inspectionId, "Pre-flight checked"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex ->
                assertThat(((BusinessException) ex).code())
                    .isEqualTo("DRONE_REGISTRATION_EXPIRED"));

    expiredDrone.updateRegistration("REG-01", "key", Instant.now().plus(30, ChronoUnit.DAYS));
    expiredDrone.changeServiceability(DroneServiceability.MAINTENANCE);

    assertThatThrownBy(() -> service.start(inspectorId, inspectionId, "Pre-flight checked"))
        .isInstanceOf(BusinessException.class)
        .satisfies(ex -> assertThat(((BusinessException) ex).code()).isEqualTo("INVALID_DRONE"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void abortAndForceAbortPreserveFieldCompletedAndSetWindowExpiredFlag() {
    ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    InspectorReliabilityEventRepository reliabilityRepo =
        mock(InspectorReliabilityEventRepository.class);
    ObjectProvider<InspectorReliabilityEventRepository> reliabilityProvider =
        mock(ObjectProvider.class);
    when(reliabilityProvider.getIfAvailable()).thenReturn(reliabilityRepo);

    InspectionFieldSessionService sessionService =
        new InspectionFieldSessionService(
            inspections,
            sessions,
            userAccess,
            entityManager,
            null,
            eventPublisher,
            null,
            reliabilityProvider);

    UUID managerId = UUID.randomUUID();
    when(userAccess.findActiveUser(managerId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(managerId, Set.of(Roles.MANAGER), "Manager")));

    UUID firstCompletedId = UUID.randomUUID();
    FieldSession firstCompleted =
        new FieldSession(
            inspectionId, FieldSession.FIELD_COMPLETED, Instant.now().minusSeconds(7200));
    ReflectionTestUtils.setField(firstCompleted, "id", firstCompletedId);

    UUID secondSessionId = UUID.randomUUID();
    FieldSession secondSession =
        new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now().minusSeconds(600));
    ReflectionTestUtils.setField(secondSession, "id", secondSessionId);

    Inspection inProgressInspection =
        new Inspection(
            ownerCustomerId,
            assetId,
            inspectorId,
            droneId,
            Instant.now().minus(1, ChronoUnit.HOURS),
            Instant.now().plus(1, ChronoUnit.HOURS));
    ReflectionTestUtils.setField(inProgressInspection, "id", inspectionId);
    inProgressInspection.moveTo(InspectionStatus.IN_PROGRESS);

    when(inspections.findAssignedByInspector(inspectionId, inspectorId))
        .thenReturn(Optional.of(inProgressInspection));
    when(inspections.findAssignedByInspectorWithLock(inspectionId, inspectorId))
        .thenReturn(Optional.of(inProgressInspection));
    when(inspections.findById(inspectionId)).thenReturn(Optional.of(inProgressInspection));
    when(inspections.findWithLockById(inspectionId)).thenReturn(Optional.of(inProgressInspection));
    when(sessions.findByIdAndInspectionId(secondSessionId, inspectionId))
        .thenReturn(Optional.of(secondSession));
    when(sessions.findByInspectionIdOrderByCreatedAtAsc(inspectionId))
        .thenReturn(List.of(firstCompleted, secondSession));
    when(sessions.saveAndFlush(any(FieldSession.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    sessionService.abort(inspectorId, inspectionId, secondSessionId, "Day 2 wind");
    assertThat(inProgressInspection.getStatus()).isEqualTo(InspectionStatus.FIELD_COMPLETED);
    verify(eventPublisher, never()).publishEvent(any(FieldSessionAbortedEvent.class));

    UUID thirdSessionId = UUID.randomUUID();
    FieldSession thirdSession =
        new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now().minusSeconds(300));
    ReflectionTestUtils.setField(thirdSession, "id", thirdSessionId);
    inProgressInspection.moveTo(InspectionStatus.IN_PROGRESS);
    when(sessions.findByIdAndInspectionId(thirdSessionId, inspectionId))
        .thenReturn(Optional.of(thirdSession));
    when(sessions.findByInspectionIdOrderByCreatedAtAsc(inspectionId))
        .thenReturn(List.of(firstCompleted, secondSession, thirdSession));

    sessionService.forceAbort(managerId, inspectionId, thirdSessionId, "Hung session");
    assertThat(inProgressInspection.getStatus()).isEqualTo(InspectionStatus.FIELD_COMPLETED);
    verify(inspections).findWithLockById(inspectionId);
    verify(entityManager, never()).refresh(any(), any(jakarta.persistence.LockModeType.class));

    // Without a prior FIELD_COMPLETED session, abort returns to SCHEDULED and sets windowExpired
    // accurately
    UUID openSessionId = UUID.randomUUID();
    FieldSession openSession =
        new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now().minusSeconds(1800));
    ReflectionTestUtils.setField(openSession, "id", openSessionId);
    Inspection openWindowInspection =
        new Inspection(
            ownerCustomerId,
            assetId,
            inspectorId,
            droneId,
            Instant.now().minus(1, ChronoUnit.HOURS),
            Instant.now().plus(2, ChronoUnit.HOURS));
    ReflectionTestUtils.setField(openWindowInspection, "id", inspectionId);
    openWindowInspection.moveTo(InspectionStatus.IN_PROGRESS);

    when(inspections.findAssignedByInspector(inspectionId, inspectorId))
        .thenReturn(Optional.of(openWindowInspection));
    when(inspections.findAssignedByInspectorWithLock(inspectionId, inspectorId))
        .thenReturn(Optional.of(openWindowInspection));
    when(inspections.findById(inspectionId)).thenReturn(Optional.of(openWindowInspection));
    when(sessions.findByIdAndInspectionId(openSessionId, inspectionId))
        .thenReturn(Optional.of(openSession));
    when(sessions.findByInspectionIdOrderByCreatedAtAsc(inspectionId))
        .thenReturn(List.of(openSession));

    sessionService.abort(inspectorId, inspectionId, openSessionId, "High wind");
    assertThat(openWindowInspection.getStatus()).isEqualTo(InspectionStatus.SCHEDULED);

    UUID expiredSessionId = UUID.randomUUID();
    FieldSession expiredSession =
        new FieldSession(inspectionId, FieldSession.IN_PROGRESS, Instant.now().minusSeconds(7200));
    ReflectionTestUtils.setField(expiredSession, "id", expiredSessionId);
    Inspection expiredWindowInspection =
        new Inspection(
            ownerCustomerId,
            assetId,
            inspectorId,
            droneId,
            Instant.now().minus(4, ChronoUnit.HOURS),
            Instant.now().minus(1, ChronoUnit.HOURS));
    ReflectionTestUtils.setField(expiredWindowInspection, "id", inspectionId);
    expiredWindowInspection.moveTo(InspectionStatus.IN_PROGRESS);

    when(inspections.findAssignedByInspector(inspectionId, inspectorId))
        .thenReturn(Optional.of(expiredWindowInspection));
    when(inspections.findAssignedByInspectorWithLock(inspectionId, inspectorId))
        .thenReturn(Optional.of(expiredWindowInspection));
    when(inspections.findById(inspectionId)).thenReturn(Optional.of(expiredWindowInspection));
    when(sessions.findByIdAndInspectionId(expiredSessionId, inspectionId))
        .thenReturn(Optional.of(expiredSession));
    when(sessions.findByInspectionIdOrderByCreatedAtAsc(inspectionId))
        .thenReturn(List.of(expiredSession));

    sessionService.abort(inspectorId, inspectionId, expiredSessionId, "Window ran out");
    assertThat(expiredWindowInspection.getStatus()).isEqualTo(InspectionStatus.SCHEDULED);

    ArgumentCaptor<FieldSessionAbortedEvent> eventCaptor =
        ArgumentCaptor.forClass(FieldSessionAbortedEvent.class);
    verify(eventPublisher, org.mockito.Mockito.times(1)).publishEvent(eventCaptor.capture());
    assertThat(eventCaptor.getValue().sessionId()).isEqualTo(expiredSessionId);
    assertThat(eventCaptor.getValue().windowExpired()).isTrue();
  }
}
