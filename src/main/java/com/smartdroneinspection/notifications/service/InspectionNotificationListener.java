package com.smartdroneinspection.notifications.service;

import com.smartdroneinspection.inspections.events.AirspaceProximityAlertEvent;
import com.smartdroneinspection.inspections.events.FieldSessionAbortedEvent;
import com.smartdroneinspection.inspections.events.FieldSessionCompletedEvent;
import com.smartdroneinspection.inspections.events.FieldSessionForceAbortedEvent;
import com.smartdroneinspection.inspections.events.FieldSessionHungEvent;
import com.smartdroneinspection.inspections.events.FlightPermitSubmittedEvent;
import com.smartdroneinspection.inspections.events.InspectionAcceptedEvent;
import com.smartdroneinspection.inspections.events.InspectionAssignedEvent;
import com.smartdroneinspection.inspections.events.InspectionAssignmentRevokedEvent;
import com.smartdroneinspection.inspections.events.InspectionAssignmentTimedOutEvent;
import com.smartdroneinspection.inspections.events.InspectionCancelledEvent;
import com.smartdroneinspection.inspections.events.InspectionDeclinedEvent;
import com.smartdroneinspection.inspections.events.InspectionOverdueEvent;
import com.smartdroneinspection.inspections.events.InspectionRescheduledEvent;
import com.smartdroneinspection.inspections.events.ReportApprovedForPayoutEvent;
import com.smartdroneinspection.inspections.events.ReportClarificationRequestedEvent;
import com.smartdroneinspection.inspections.events.ReportPublishedEvent;
import com.smartdroneinspection.inspections.events.ReportReturnedEvent;
import com.smartdroneinspection.inspections.events.ReportSubmittedEvent;
import com.smartdroneinspection.inspections.events.ReportWithdrawnEvent;
import com.smartdroneinspection.inspections.events.VideoProcessingFinishedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Records in-app notifications for inspection assignments and field-session aborts. */
@Component
public class InspectionNotificationListener {

  private static final Logger log = LoggerFactory.getLogger(InspectionNotificationListener.class);

  private final InspectionNotificationService inspectionNotificationService;

  public InspectionNotificationListener(
      InspectionNotificationService inspectionNotificationService) {
    this.inspectionNotificationService = inspectionNotificationService;
  }

  @ApplicationModuleListener
  public void onInspectionAssigned(InspectionAssignedEvent event) {
    log.info("Handling InspectionAssignedEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordInspectionAssignment(
        event.inspectionId(),
        event.ownerCustomerId(),
        event.inspectorId(),
        event.plannedStartAt(),
        event.reassignment(),
        event.droneOnlyChange());
  }

  @ApplicationModuleListener
  public void onFieldSessionAborted(FieldSessionAbortedEvent event) {
    log.info("Handling FieldSessionAbortedEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordFieldSessionAborted(
        event.inspectionId(),
        event.ownerCustomerId(),
        event.inspectorId(),
        event.abortReason(),
        event.windowExpired());
  }

  @ApplicationModuleListener
  public void onInspectionDeclined(InspectionDeclinedEvent event) {
    log.info("Handling InspectionDeclinedEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordInspectionDeclined(
        event.inspectionId(), event.inspectorId(), event.declineReason());
  }

  @ApplicationModuleListener
  public void onInspectionOverdue(InspectionOverdueEvent event) {
    log.info("Handling InspectionOverdueEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordInspectionOverdue(
        event.inspectionId(), event.inspectorId(), event.plannedEndAt());
  }

  @ApplicationModuleListener
  public void onFieldSessionHung(FieldSessionHungEvent event) {
    log.info("Handling FieldSessionHungEvent for session {}", event.sessionId());
    inspectionNotificationService.recordFieldSessionHung(
        event.inspectionId(), event.sessionId(), event.startedAt());
  }

  @ApplicationModuleListener
  public void onFieldSessionForceAborted(FieldSessionForceAbortedEvent event) {
    log.info("Handling FieldSessionForceAbortedEvent for session {}", event.sessionId());
    inspectionNotificationService.recordFieldSessionForceAborted(
        event.inspectionId(),
        event.ownerCustomerId(),
        event.inspectorId(),
        event.sessionId(),
        event.reason());
  }

  @ApplicationModuleListener
  public void onInspectionRescheduled(InspectionRescheduledEvent event) {
    log.info("Handling InspectionRescheduledEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordInspectionRescheduled(
        event.inspectionId(), event.inspectorId(), event.ownerCustomerId(), event.plannedStartAt());
  }

  @ApplicationModuleListener
  public void onInspectionAssignmentRevoked(InspectionAssignmentRevokedEvent event) {
    log.info("Handling InspectionAssignmentRevokedEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordInspectionAssignmentRevoked(
        event.inspectionId(),
        event.ownerCustomerId(),
        event.previousInspectorId(),
        event.newInspectorId(),
        event.revokedAt());
  }

  @ApplicationModuleListener
  public void onInspectionAssignmentTimedOut(InspectionAssignmentTimedOutEvent event) {
    log.info("Handling InspectionAssignmentTimedOutEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordAssignmentAcceptanceTimeout(
        event.inspectionId(),
        event.inspectorId(),
        event.requestId(),
        event.assignedManagerId(),
        event.timeoutHours(),
        event.timedOutAt());
  }

  @ApplicationModuleListener
  public void onReportSubmitted(ReportSubmittedEvent event) {
    log.info("Handling ReportSubmittedEvent for report version {}", event.reportVersionId());
    inspectionNotificationService.recordReportSubmitted(
        event.inspectionId(),
        event.reportVersionId(),
        event.versionNo(),
        event.submittedByUserId(),
        event.submittedAt());
  }

  @ApplicationModuleListener
  public void onReportReturned(ReportReturnedEvent event) {
    log.info("Handling ReportReturnedEvent for report version {}", event.reportVersionId());
    inspectionNotificationService.recordReportReturned(
        event.inspectionId(),
        event.reportVersionId(),
        event.versionNo(),
        event.inspectorId(),
        event.reason(),
        event.returnedAt());
  }

  @ApplicationModuleListener
  public void onReportPublished(ReportPublishedEvent event) {
    log.info("Handling ReportPublishedEvent for report version {}", event.reportVersionId());
    inspectionNotificationService.recordReportPublished(
        event.inspectionId(), event.reportVersionId(), event.ownerCustomerId());
  }

  @ApplicationModuleListener
  public void onFlightPermitSubmitted(FlightPermitSubmittedEvent event) {
    log.debug(
        "Ignoring routine FlightPermitSubmittedEvent for inspection {} (audit trail only)",
        event.inspectionId());
  }

  @ApplicationModuleListener
  public void onInspectorRated(
      com.smartdroneinspection.inspections.events.InspectorRatedEvent event) {
    log.info(
        "Handling InspectorRatedEvent for inspection {} (inspector={})",
        event.inspectionId(),
        event.inspectorId());
    inspectionNotificationService.recordInspectorRated(
        event.ratingId(),
        event.inspectionId(),
        event.inspectorId(),
        event.raterRole(),
        event.overallScore(),
        event.updated(),
        event.occurredAt());
  }

  @ApplicationModuleListener
  public void onInspectionAccepted(InspectionAcceptedEvent event) {
    log.info("Handling InspectionAcceptedEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordInspectionAccepted(
        event.inspectionId(), event.ownerCustomerId(), event.inspectorId(), event.acceptedAt());
  }

  @ApplicationModuleListener
  public void onInspectionCancelled(InspectionCancelledEvent event) {
    log.info("Handling InspectionCancelledEvent for inspection {}", event.inspectionId());
    inspectionNotificationService.recordInspectionCancelled(
        event.inspectionId(),
        event.ownerCustomerId(),
        event.inspectorId(),
        event.reason(),
        event.cancelledAt());
  }

  @ApplicationModuleListener
  public void onFieldSessionCompleted(FieldSessionCompletedEvent event) {
    log.info("Handling FieldSessionCompletedEvent for session {}", event.sessionId());
    inspectionNotificationService.recordFieldSessionCompleted(
        event.inspectionId(),
        event.sessionId(),
        event.ownerCustomerId(),
        event.missionTitle(),
        event.endedAt());
  }

  @ApplicationModuleListener
  public void onReportApprovedForPayout(ReportApprovedForPayoutEvent event) {
    log.info("Handling ReportApprovedForPayoutEvent for report {}", event.reportVersionId());
    inspectionNotificationService.recordReportApprovedForPayout(
        event.inspectionId(),
        event.reportVersionId(),
        event.versionNo(),
        event.inspectorId(),
        event.approvedAt());
  }

  @ApplicationModuleListener
  public void onReportWithdrawn(ReportWithdrawnEvent event) {
    log.info("Handling ReportWithdrawnEvent for report {}", event.reportVersionId());
    inspectionNotificationService.recordReportWithdrawn(
        event.inspectionId(), event.reportVersionId(), event.versionNo(), event.withdrawnAt());
  }

  @ApplicationModuleListener
  public void onReportClarificationRequested(ReportClarificationRequestedEvent event) {
    log.info("Handling ReportClarificationRequestedEvent for report {}", event.reportVersionId());
    inspectionNotificationService.recordReportClarificationRequested(
        event.inspectionId(),
        event.reportVersionId(),
        event.versionNo(),
        event.reason(),
        event.clarificationCount(),
        event.requestedAt());
  }

  @ApplicationModuleListener
  public void onVideoProcessingFinished(VideoProcessingFinishedEvent event) {
    log.info("Handling VideoProcessingFinishedEvent for evidence {}", event.evidenceId());
    inspectionNotificationService.recordVideoProcessingFinished(
        event.evidenceId(),
        event.inspectionId(),
        event.inspectorId(),
        event.fileName(),
        event.success(),
        event.errorMessage(),
        event.finishedAt());
  }

  @ApplicationModuleListener
  public void onAirspaceProximityAlert(AirspaceProximityAlertEvent event) {
    log.info(
        "Handling AirspaceProximityAlertEvent {} for inspection {} (severity={})",
        event.violationId(),
        event.inspectionId(),
        event.violationSeverity());
    inspectionNotificationService.recordAirspaceProximityAlert(
        event.inspectionId(),
        event.fieldSessionId(),
        event.inspectorId(),
        event.zoneCode(),
        event.zoneName(),
        event.violationSeverity(),
        event.distanceToZoneMeters(),
        event.detectionSource(),
        event.detectedAt());
  }
}
