package com.smartdroneinspection.inspections.repository;

import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.enums.InspectionStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface InspectionRepository
    extends JpaRepository<Inspection, UUID>, JpaSpecificationExecutor<Inspection> {

  Optional<Inspection> findByIdAndOwnerCustomerId(UUID id, UUID ownerCustomerId);

  boolean existsByAssetId(UUID assetId);

  @Query(
      "select count(i) > 0 from Inspection i where i.sourceInspectionId = :sourceInspectionId "
          + "and i.status not in (com.smartdroneinspection.inspections.domain.enums.InspectionStatus.COMPLETED, "
          + "com.smartdroneinspection.inspections.domain.enums.InspectionStatus.CANCELLED)")
  boolean existsOpenReinspectionForSource(@Param("sourceInspectionId") UUID sourceInspectionId);

  @Query("select distinct i.assetId from Inspection i where i.assetId in :assetIds")
  List<UUID> findDistinctAssetIdsByAssetIdIn(@Param("assetIds") Collection<UUID> assetIds);

  Optional<Inspection> findByIdAndOwnerCustomerIdAndInspectorId(
      UUID id, UUID ownerCustomerId, UUID inspectorId);

  /**
   * The inspector assigned to this inspection, whether a partner dispatch or an owned assignment.
   */
  @Query(
      "select inspection from Inspection inspection where inspection.id = :id "
          + "and inspection.inspectorId = :inspectorId")
  Optional<Inspection> findAssignedByInspector(
      @Param("id") UUID id, @Param("inspectorId") UUID inspectorId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @QueryHints(
      value = {
        @QueryHint(name = "jakarta.persistence.cache.storeMode", value = "REFRESH"),
        @QueryHint(name = "jakarta.persistence.cache.retrieveMode", value = "BYPASS")
      })
  @Query(
      "select inspection from Inspection inspection where inspection.id = :id "
          + "and inspection.inspectorId = :inspectorId")
  Optional<Inspection> findAssignedByInspectorWithLock(
      @Param("id") UUID id, @Param("inspectorId") UUID inspectorId);

  @Query("select i from Inspection i where i.inspectorId = :inspectorId")
  Page<Inspection> findByInspectorId(@Param("inspectorId") UUID inspectorId, Pageable pageable);

  @Query(
      value =
          "select i from Inspection i where i.inspectorId = :inspectorId "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)",
      countQuery =
          "select count(i) from Inspection i where i.inspectorId = :inspectorId "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)")
  Page<Inspection> findWithReportByInspectorId(
      @Param("inspectorId") UUID inspectorId, Pageable pageable);

  List<Inspection> findByOwnerCustomerIdOrderByCreatedAtDesc(UUID ownerCustomerId);

  Page<Inspection> findByOwnerCustomerId(UUID ownerCustomerId, Pageable pageable);

  /** Assigned Inspectors retain their owned rows plus MF2 partner assignments. */
  @Query(
      value =
          "select i from Inspection i where i.inspectorId = :inspectorId "
              + "and (i.ownerCustomerId = :ownerCustomerId or i.partnerAssignment = true)",
      countQuery =
          "select count(i) from Inspection i where i.inspectorId = :inspectorId "
              + "and (i.ownerCustomerId = :ownerCustomerId or i.partnerAssignment = true)")
  Page<Inspection> findByOwnerCustomerIdAndInspectorId(
      @Param("ownerCustomerId") UUID ownerCustomerId,
      @Param("inspectorId") UUID inspectorId,
      Pageable pageable);

  Page<Inspection> findByInspectorIdAndPartnerAssignmentTrue(UUID inspectorId, Pageable pageable);

  @Query(
      value =
          "select i from Inspection i where i.inspectorId = :inspectorId "
              + "and i.partnerAssignment = true "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)",
      countQuery =
          "select count(i) from Inspection i where i.inspectorId = :inspectorId "
              + "and i.partnerAssignment = true "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)")
  Page<Inspection> findWithReportByInspectorIdAndPartnerAssignmentTrue(
      @Param("inspectorId") UUID inspectorId, Pageable pageable);

  /**
   * Report review scope. The {@code exists} subquery keeps this one paged query rather than loading
   * every report and filtering in memory, so totalCount describes the filtered set.
   */
  @Query(
      value =
          "select i from Inspection i where i.ownerCustomerId = :ownerCustomerId "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)",
      countQuery =
          "select count(i) from Inspection i where i.ownerCustomerId = :ownerCustomerId "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)")
  Page<Inspection> findWithReportByOwnerCustomerId(
      @Param("ownerCustomerId") UUID ownerCustomerId, Pageable pageable);

  @Query(
      value =
          "select i from Inspection i where i.inspectorId = :inspectorId "
              + "and (i.ownerCustomerId = :ownerCustomerId or i.partnerAssignment = true) "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)",
      countQuery =
          "select count(i) from Inspection i where i.inspectorId = :inspectorId "
              + "and (i.ownerCustomerId = :ownerCustomerId or i.partnerAssignment = true) "
              + "and exists (select v.id from InspectionReport v where v.inspectionId = i.id)")
  Page<Inspection> findWithReportByOwnerCustomerIdAndInspectorId(
      @Param("ownerCustomerId") UUID ownerCustomerId,
      @Param("inspectorId") UUID inspectorId,
      Pageable pageable);

  @Query(
      value =
          "select i from Inspection i where "
              + "exists (select v.id from InspectionReport v where v.inspectionId = i.id)",
      countQuery =
          "select count(i) from Inspection i where "
              + "exists (select v.id from InspectionReport v where v.inspectionId = i.id)")
  Page<Inspection> findWithReport(Pageable pageable);

  @Query(
      value =
          """
          SELECT i.*
          FROM inspections i
          LEFT JOIN service_request_occurrences sro ON sro.inspection_id = i.id
          LEFT JOIN service_invoices si ON si.occurrence_id = sro.id
          CROSS JOIN LATERAL (
            SELECT
              EXISTS (
                SELECT 1
                FROM field_sessions fs
                WHERE fs.inspection_id = i.id
                  AND fs.status = 'ABORTED'
                  AND fs.created_at = (
                    SELECT MAX(fs2.created_at)
                    FROM field_sessions fs2
                    WHERE fs2.inspection_id = i.id
                  )
              ) AS latest_aborted,
              (i.status IN ('SCHEDULED', 'FIELD_COMPLETED')
                AND i.assignment_status = 'DECLINED') AS is_declined
          ) flags
          CROSS JOIN LATERAL (
            SELECT
              (i.status = 'SCHEDULED'
                AND i.assignment_status <> 'DECLINED'
                AND (i.overdue_notified_at IS NOT NULL
                  OR (i.planned_end_at IS NOT NULL AND i.planned_end_at < :now))
                AND NOT flags.latest_aborted) AS is_overdue,
              (i.status IN ('SCHEDULED', 'FIELD_COMPLETED')
                AND flags.latest_aborted) AS is_session_aborted
          ) urgency
          CROSS JOIN LATERAL (
            SELECT CASE
              WHEN urgency.is_overdue OR flags.is_declined OR urgency.is_session_aborted THEN 1
              WHEN i.status = 'IN_PROGRESS' THEN 2
              WHEN i.status = 'SCHEDULED' THEN 3
              WHEN i.status IN ('FIELD_COMPLETED', 'UNDER_REVIEW') THEN 4
              WHEN i.status = 'COMPLETED' THEN 5
              WHEN i.status = 'CANCELLED' THEN 6
              ELSE 7
            END AS priority_tier
          ) tier
          WHERE (CAST(:ownerCustomerId AS uuid) IS NULL OR i.owner_customer_id = CAST(:ownerCustomerId AS uuid))
            AND (CAST(:inspectorId AS uuid) IS NULL OR i.inspector_id = CAST(:inspectorId AS uuid))
            AND (:withReport = FALSE
              OR EXISTS (SELECT 1 FROM inspection_reports r WHERE r.inspection_id = i.id))
            AND (
              CAST(:statusFilter AS varchar) = 'ALL'
              OR (CAST(:statusFilter AS varchar) = 'SCHEDULED' AND i.status = 'SCHEDULED')
              OR (CAST(:statusFilter AS varchar) = 'IN_PROGRESS' AND i.status = 'IN_PROGRESS')
              OR (CAST(:statusFilter AS varchar) = 'FIELD_COMPLETED' AND i.status = 'FIELD_COMPLETED')
              OR (CAST(:statusFilter AS varchar) = 'COMPLETED' AND i.status = 'COMPLETED')
              OR (CAST(:statusFilter AS varchar) = 'CANCELLED' AND i.status = 'CANCELLED')
              OR (CAST(:statusFilter AS varchar) = 'UNDER_REVIEW' AND (
                i.status = 'UNDER_REVIEW'
                OR EXISTS (
                  SELECT 1 FROM inspection_reports r
                  WHERE r.inspection_id = i.id AND r.status = 'SUBMITTED'
                )
              ))
              OR (CAST(:statusFilter AS varchar) = 'REASSIGNMENT_REQUIRED' AND flags.is_declined)
              OR (CAST(:statusFilter AS varchar) = 'PENDING_ACCEPTANCE'
                AND i.status IN ('SCHEDULED', 'FIELD_COMPLETED')
                AND i.assignment_status = 'PENDING_ACCEPTANCE')
              OR (CAST(:statusFilter AS varchar) = 'SESSION_ABORTED' AND urgency.is_session_aborted)
              OR (CAST(:statusFilter AS varchar) = 'OVERDUE' AND urgency.is_overdue)
            )
          ORDER BY
            CASE WHEN CAST(:sortOrder AS varchar) = 'PRIORITY' THEN tier.priority_tier END ASC,
            CASE WHEN CAST(:sortOrder AS varchar) = 'PRIORITY' AND tier.priority_tier IN (1, 2, 3) THEN i.planned_start_at END ASC NULLS LAST,
            CASE WHEN CAST(:sortOrder AS varchar) = 'PRIORITY' AND tier.priority_tier IN (4, 6) THEN i.updated_at END DESC NULLS LAST,
            CASE WHEN CAST(:sortOrder AS varchar) = 'PRIORITY' AND tier.priority_tier = 5 THEN i.planned_start_at END DESC NULLS LAST,
            CASE WHEN CAST(:sortOrder AS varchar) = 'SCHEDULE_ASC' THEN i.planned_start_at END ASC NULLS LAST,
            CASE WHEN CAST(:sortOrder AS varchar) = 'SCHEDULE_DESC' THEN i.planned_start_at END DESC NULLS LAST,
            CASE WHEN CAST(:sortOrder AS varchar) = 'AMOUNT_DESC' THEN si.total_price END DESC NULLS LAST,
            i.updated_at DESC,
            i.id DESC
          """,
      countQuery =
          """
          SELECT COUNT(*)
          FROM inspections i
          CROSS JOIN LATERAL (
            SELECT
              EXISTS (
                SELECT 1
                FROM field_sessions fs
                WHERE fs.inspection_id = i.id
                  AND fs.status = 'ABORTED'
                  AND fs.created_at = (
                    SELECT MAX(fs2.created_at)
                    FROM field_sessions fs2
                    WHERE fs2.inspection_id = i.id
                  )
              ) AS latest_aborted,
              (i.status IN ('SCHEDULED', 'FIELD_COMPLETED')
                AND i.assignment_status = 'DECLINED') AS is_declined
          ) flags
          CROSS JOIN LATERAL (
            SELECT
              (i.status = 'SCHEDULED'
                AND i.assignment_status <> 'DECLINED'
                AND (i.overdue_notified_at IS NOT NULL
                  OR (i.planned_end_at IS NOT NULL AND i.planned_end_at < :now))
                AND NOT flags.latest_aborted) AS is_overdue,
              (i.status IN ('SCHEDULED', 'FIELD_COMPLETED')
                AND flags.latest_aborted) AS is_session_aborted
          ) urgency
          WHERE (CAST(:ownerCustomerId AS uuid) IS NULL OR i.owner_customer_id = CAST(:ownerCustomerId AS uuid))
            AND (CAST(:inspectorId AS uuid) IS NULL OR i.inspector_id = CAST(:inspectorId AS uuid))
            AND (:withReport = FALSE
              OR EXISTS (SELECT 1 FROM inspection_reports r WHERE r.inspection_id = i.id))
            AND (
              CAST(:statusFilter AS varchar) = 'ALL'
              OR (CAST(:statusFilter AS varchar) = 'SCHEDULED' AND i.status = 'SCHEDULED')
              OR (CAST(:statusFilter AS varchar) = 'IN_PROGRESS' AND i.status = 'IN_PROGRESS')
              OR (CAST(:statusFilter AS varchar) = 'FIELD_COMPLETED' AND i.status = 'FIELD_COMPLETED')
              OR (CAST(:statusFilter AS varchar) = 'COMPLETED' AND i.status = 'COMPLETED')
              OR (CAST(:statusFilter AS varchar) = 'CANCELLED' AND i.status = 'CANCELLED')
              OR (CAST(:statusFilter AS varchar) = 'UNDER_REVIEW' AND (
                i.status = 'UNDER_REVIEW'
                OR EXISTS (
                  SELECT 1 FROM inspection_reports r
                  WHERE r.inspection_id = i.id AND r.status = 'SUBMITTED'
                )
              ))
              OR (CAST(:statusFilter AS varchar) = 'REASSIGNMENT_REQUIRED' AND flags.is_declined)
              OR (CAST(:statusFilter AS varchar) = 'PENDING_ACCEPTANCE'
                AND i.status IN ('SCHEDULED', 'FIELD_COMPLETED')
                AND i.assignment_status = 'PENDING_ACCEPTANCE')
              OR (CAST(:statusFilter AS varchar) = 'SESSION_ABORTED' AND urgency.is_session_aborted)
              OR (CAST(:statusFilter AS varchar) = 'OVERDUE' AND urgency.is_overdue)
            )
          """,
      nativeQuery = true)
  Page<Inspection> findPageFiltered(
      @Param("ownerCustomerId") UUID ownerCustomerId,
      @Param("inspectorId") UUID inspectorId,
      @Param("withReport") boolean withReport,
      @Param("statusFilter") String statusFilter,
      @Param("sortOrder") String sortOrder,
      @Param("now") java.time.Instant now,
      Pageable pageable);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @QueryHints(
      value = {
        @QueryHint(name = "jakarta.persistence.cache.storeMode", value = "REFRESH"),
        @QueryHint(name = "jakarta.persistence.cache.retrieveMode", value = "BYPASS")
      })
  @Query(
      "select inspection from Inspection inspection "
          + "where inspection.id = :id and inspection.ownerCustomerId = :ownerCustomerId")
  Optional<Inspection> findWithLockByIdAndOwnerCustomerId(
      @Param("id") UUID id, @Param("ownerCustomerId") UUID ownerCustomerId);

  List<Inspection> findByOwnerCustomerIdAndInspectorIdOrderByUpdatedAtDesc(
      UUID ownerCustomerId, UUID inspectorId);

  List<Inspection> findByOwnerCustomerIdAndStatusOrderByUpdatedAtDesc(
      UUID ownerCustomerId, InspectionStatus status);

  @Query(
      "select count(i) > 0 from Inspection i where i.ownerCustomerId = :ownerCustomerId "
          + "and (i.inspectorId = :inspectorId or i.droneId = :droneId) "
          + "and i.assignmentStatus <> com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.DECLINED "
          + "and i.status not in (com.smartdroneinspection.inspections.domain.enums.InspectionStatus.CANCELLED, com.smartdroneinspection.inspections.domain.enums.InspectionStatus.COMPLETED) "
          + "and i.plannedStartAt is not null and i.plannedEndAt is not null "
          + "and i.plannedStartAt < :end and i.plannedEndAt > :start")
  boolean hasScheduleConflictByOwner(
      @Param("ownerCustomerId") UUID ownerCustomerId,
      @Param("inspectorId") UUID inspectorId,
      @Param("droneId") UUID droneId,
      @Param("start") java.time.Instant start,
      @Param("end") java.time.Instant end);

  @Query(
      "select count(i) > 0 from Inspection i where i.ownerCustomerId = :ownerCustomerId "
          + "and i.id <> :excludeInspectionId "
          + "and (i.inspectorId = :inspectorId or i.droneId = :droneId) "
          + "and i.assignmentStatus <> com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.DECLINED "
          + "and i.status not in (com.smartdroneinspection.inspections.domain.enums.InspectionStatus.CANCELLED, com.smartdroneinspection.inspections.domain.enums.InspectionStatus.COMPLETED) "
          + "and i.plannedStartAt is not null and i.plannedEndAt is not null "
          + "and i.plannedStartAt < :end and i.plannedEndAt > :start")
  boolean hasScheduleConflictByOwnerExcluding(
      @Param("ownerCustomerId") UUID ownerCustomerId,
      @Param("inspectorId") UUID inspectorId,
      @Param("droneId") UUID droneId,
      @Param("start") java.time.Instant start,
      @Param("end") java.time.Instant end,
      @Param("excludeInspectionId") UUID excludeInspectionId);

  @Query(
      "select count(i) > 0 from Inspection i where "
          + "(i.inspectorId = :inspectorId or i.droneId = :droneId) "
          + "and i.assignmentStatus <> com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.DECLINED "
          + "and i.status not in (com.smartdroneinspection.inspections.domain.enums.InspectionStatus.CANCELLED, com.smartdroneinspection.inspections.domain.enums.InspectionStatus.COMPLETED) "
          + "and i.plannedStartAt is not null and i.plannedEndAt is not null "
          + "and i.plannedStartAt < :end and i.plannedEndAt > :start")
  boolean hasPlatformPartnerScheduleConflict(
      @Param("inspectorId") UUID inspectorId,
      @Param("droneId") UUID droneId,
      @Param("start") java.time.Instant start,
      @Param("end") java.time.Instant end);

  @Query(
      "select count(i) > 0 from Inspection i where "
          + "i.id <> :excludeInspectionId "
          + "and (i.inspectorId = :inspectorId or i.droneId = :droneId) "
          + "and i.assignmentStatus <> com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.DECLINED "
          + "and i.status not in (com.smartdroneinspection.inspections.domain.enums.InspectionStatus.CANCELLED, com.smartdroneinspection.inspections.domain.enums.InspectionStatus.COMPLETED) "
          + "and i.plannedStartAt is not null and i.plannedEndAt is not null "
          + "and i.plannedStartAt < :end and i.plannedEndAt > :start")
  boolean hasPlatformPartnerScheduleConflictExcluding(
      @Param("inspectorId") UUID inspectorId,
      @Param("droneId") UUID droneId,
      @Param("start") java.time.Instant start,
      @Param("end") java.time.Instant end,
      @Param("excludeInspectionId") UUID excludeInspectionId);

  @Query(
      "select i from Inspection i where i.id <> :excludeInspectionId "
          + "and i.assignmentStatus <> com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.DECLINED "
          + "and i.status not in (com.smartdroneinspection.inspections.domain.enums.InspectionStatus.CANCELLED, com.smartdroneinspection.inspections.domain.enums.InspectionStatus.COMPLETED) "
          + "and i.plannedStartAt is not null and i.plannedEndAt is not null "
          + "and i.plannedStartAt < :to and i.plannedEndAt > :from "
          + "order by i.plannedStartAt asc")
  List<Inspection> findActiveScheduledWindowsInRangeExcluding(
      @Param("from") java.time.Instant from,
      @Param("to") java.time.Instant to,
      @Param("excludeInspectionId") UUID excludeInspectionId);

  @Query(
      "select i from Inspection i where i.status = com.smartdroneinspection.inspections.domain.enums.InspectionStatus.SCHEDULED "
          + "and i.assignmentStatus <> com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.DECLINED "
          + "and i.overdueNotifiedAt is null "
          + "and i.plannedEndAt is not null and i.plannedEndAt < :cutoff "
          + "and not exists (select fs.id from FieldSession fs where fs.inspectionId = i.id)")
  List<Inspection> findScheduledOverdueWithoutSession(@Param("cutoff") java.time.Instant cutoff);

  @Query(
      "select i from Inspection i where i.status = com.smartdroneinspection.inspections.domain.enums.InspectionStatus.SCHEDULED "
          + "and i.assignmentStatus <> com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.DECLINED "
          + "and i.overdueNotifiedAt is null "
          + "and i.plannedEndAt is not null and i.plannedEndAt < :cutoff "
          + "and exists (select fs.id from FieldSession fs where fs.inspectionId = i.id and fs.status = 'ABORTED') "
          + "and not exists (select fs2.id from FieldSession fs2 where fs2.inspectionId = i.id and fs2.status in ('IN_PROGRESS', 'PLANNED', 'FIELD_COMPLETED'))")
  List<Inspection> findScheduledOverdueAfterAbort(@Param("cutoff") java.time.Instant cutoff);

  @Query(
      "select count(i) > 0 from Inspection i where i.id = :inspectionId "
          + "and i.partnerAssignment = true and i.inspectorId = :inspectorId")
  boolean isPartnerInspectionAssignedTo(
      @Param("inspectionId") UUID inspectionId, @Param("inspectorId") UUID inspectorId);

  @Query(
      "select i from Inspection i where i.status = com.smartdroneinspection.inspections.domain.enums.InspectionStatus.SCHEDULED "
          + "and i.assignmentStatus = com.smartdroneinspection.inspections.domain.enums.AssignmentStatus.PENDING_ACCEPTANCE "
          + "and i.assignmentRequestedAt is not null and i.assignmentRequestedAt <= :cutoff")
  List<Inspection> findPendingAcceptanceExpiredBefore(@Param("cutoff") java.time.Instant cutoff);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @QueryHints(
      value = {
        @QueryHint(name = "jakarta.persistence.cache.storeMode", value = "REFRESH"),
        @QueryHint(name = "jakarta.persistence.cache.retrieveMode", value = "BYPASS")
      })
  @Query("select i from Inspection i where i.id = :id")
  Optional<Inspection> findWithLockById(@Param("id") UUID id);

  List<Inspection> findByOwnerCustomerIdAndInspectorIdIsNotNullOrderByCreatedAtDesc(
      UUID ownerCustomerId);

  List<Inspection> findByInspectorIdOrderByCreatedAtDesc(UUID inspectorId);
}
