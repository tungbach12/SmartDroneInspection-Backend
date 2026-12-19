package com.smartdroneinspection.contracts.repository;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServiceRequestOccurrenceRepository
    extends JpaRepository<ServiceRequestOccurrence, UUID> {

  List<ServiceRequestOccurrence> findByRequestIdOrderByOccurrenceIndexAsc(UUID requestId);

  List<ServiceRequestOccurrence> findByInspectorIdAndStatusOrderByPlannedStartAtAsc(
      UUID inspectorId, ServiceRequestOccurrence.OccurrenceStatus status);

  List<ServiceRequestOccurrence> findByRequestIdAndInspectorIdAndStatusOrderByOccurrenceIndexAsc(
      UUID requestId, UUID inspectorId, ServiceRequestOccurrence.OccurrenceStatus status);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence "
          + "join ServiceRequest request on request.id = occurrence.requestId "
          + "join occurrence.payment payment "
          + "where request.ownerCustomerId = :ownerId "
          + "and payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE "
          + "order by coalesce(payment.paymentDueAt, occurrence.plannedEndAt, occurrence.createdAt) asc, occurrence.id desc")
  List<ServiceRequestOccurrence> findPendingOrDueByCustomer(@Param("ownerId") UUID ownerId);

  @Query(
      value =
          "select occurrence from ServiceRequestOccurrence occurrence "
              + "join ServiceRequest request on request.id = occurrence.requestId "
              + "where request.ownerCustomerId = :ownerId "
              + "and occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
              + "order by occurrence.payment.paymentConfirmedAt desc, occurrence.id desc",
      countQuery =
          "select count(occurrence) from ServiceRequestOccurrence occurrence "
              + "join ServiceRequest request on request.id = occurrence.requestId "
              + "where request.ownerCustomerId = :ownerId "
              + "and occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID")
  org.springframework.data.domain.Page<ServiceRequestOccurrence> pagePaidByCustomer(
      @Param("ownerId") UUID ownerId, org.springframework.data.domain.Pageable pageable);

  @Query(
      value =
          "select occurrence from ServiceRequestOccurrence occurrence "
              + "where occurrence.inspectorId = :inspectorId "
              + "and (occurrence.payout.payoutStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID or occurrence.payout.advanceAmount is not null) "
              + "order by coalesce(occurrence.payout.payoutRecordedAt, occurrence.payout.advanceRecordedAt) desc, occurrence.id desc",
      countQuery =
          "select count(occurrence) from ServiceRequestOccurrence occurrence "
              + "where occurrence.inspectorId = :inspectorId "
              + "and (occurrence.payout.payoutStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID or occurrence.payout.advanceAmount is not null)")
  org.springframework.data.domain.Page<ServiceRequestOccurrence> pagePaidByInspector(
      @Param("inspectorId") UUID inspectorId, org.springframework.data.domain.Pageable pageable);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence "
          + "join ServiceRequest request on request.id = occurrence.requestId "
          + "where request.ownerCustomerId = :ownerId and occurrence.id = :occurrenceId "
          + "and occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID")
  Optional<ServiceRequestOccurrence> findPaidByCustomer(
      @Param("ownerId") UUID ownerId, @Param("occurrenceId") UUID occurrenceId);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence "
          + "where occurrence.inspectorId = :inspectorId and occurrence.id = :occurrenceId "
          + "and (occurrence.payout.payoutStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID or occurrence.payout.advanceAmount is not null)")
  Optional<ServiceRequestOccurrence> findPaidByInspector(
      @Param("inspectorId") UUID inspectorId, @Param("occurrenceId") UUID occurrenceId);

  @Query(
      value =
          "select occurrence from ServiceRequestOccurrence occurrence "
              + "where occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
              + "order by occurrence.payment.paymentConfirmedAt desc, occurrence.id desc",
      countQuery =
          "select count(occurrence) from ServiceRequestOccurrence occurrence "
              + "where occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID")
  org.springframework.data.domain.Page<ServiceRequestOccurrence> pagePaidForManager(
      org.springframework.data.domain.Pageable pageable);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence left join occurrence.payout payout "
          + "where occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
          + "or payout.advanceAmount is not null or payout.payoutStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID")
  List<ServiceRequestOccurrence> findAllCollectedOrDisbursedForManager();

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence "
          + "where occurrence.id = :occurrenceId "
          + "and occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID")
  Optional<ServiceRequestOccurrence> findPaidByIdForManager(
      @Param("occurrenceId") UUID occurrenceId);

  @Query(
      "select (count(occurrence) > 0) from ServiceRequestOccurrence occurrence "
          + "where occurrence.id <> :occurrenceId "
          + "and occurrence.payout.payoutReference is not null "
          + "and lower(occurrence.payout.payoutReference) = lower(:payoutReference)")
  boolean existsOtherByPayoutReferenceIgnoreCase(
      @Param("occurrenceId") UUID occurrenceId, @Param("payoutReference") String payoutReference);

  @Query(
      "select (count(o) > 0) from ServiceRequestOccurrence o where lower(o.payout.advanceReference) = lower(:reference)")
  boolean existsPayoutAdvanceReference(@Param("reference") String reference);

  @Query(
      value =
          "select occurrence from ServiceRequestOccurrence occurrence left join occurrence.payout payout "
              + "where occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
              + "or payout.advanceAmount is not null or payout.payoutStatus in ("
              + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE, "
              + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID) "
              + "order by coalesce(payout.payoutRecordedAt, occurrence.payment.paymentConfirmedAt, payout.updatedAt, occurrence.updatedAt) desc, occurrence.id desc",
      countQuery =
          "select count(occurrence) from ServiceRequestOccurrence occurrence left join occurrence.payout payout "
              + "where occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
              + "or payout.advanceAmount is not null or payout.payoutStatus in ("
              + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE, "
              + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID)")
  org.springframework.data.domain.Page<ServiceRequestOccurrence> pagePayoutTrackableForManager(
      org.springframework.data.domain.Pageable pageable);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence left join occurrence.payout payout "
          + "where occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
          + "or payout.advanceAmount is not null or payout.payoutStatus in ("
          + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE, "
          + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID) "
          + "order by coalesce(payout.payoutRecordedAt, occurrence.payment.paymentConfirmedAt, payout.updatedAt, occurrence.updatedAt) desc, occurrence.id desc")
  List<ServiceRequestOccurrence> findAllPayoutTrackableForManager();

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence left join occurrence.payout payout "
          + "where occurrence.id = :occurrenceId "
          + "and (occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
          + "or payout.advanceAmount is not null or payout.payoutStatus in ("
          + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE, "
          + "com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID))")
  Optional<ServiceRequestOccurrence> findFinanceHistoryByIdForManager(
      @Param("occurrenceId") UUID occurrenceId);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence "
          + "join ServiceRequest request on request.id = occurrence.requestId "
          + "where request.ownerCustomerId = :customerId "
          + "and occurrence.payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAID "
          + "order by occurrence.payment.paymentConfirmedAt desc, occurrence.id desc")
  org.springframework.data.domain.Page<ServiceRequestOccurrence> findPaidHistoryForCustomer(
      @Param("customerId") UUID customerId, org.springframework.data.domain.Pageable pageable);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence "
          + "where occurrence.inspectorId = :inspectorId "
          + "and occurrence.payout.payoutStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePayoutStatus.PAID "
          + "order by occurrence.payout.payoutRecordedAt desc, occurrence.id desc")
  org.springframework.data.domain.Page<ServiceRequestOccurrence> findPaidPayoutHistoryForInspector(
      @Param("inspectorId") UUID inspectorId, org.springframework.data.domain.Pageable pageable);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select occurrence from ServiceRequestOccurrence occurrence where occurrence.id = :id")
  Optional<ServiceRequestOccurrence> findWithLockById(@Param("id") UUID id);

  Optional<ServiceRequestOccurrence> findByInspectionId(UUID inspectionId);

  List<ServiceRequestOccurrence> findByInspectionIdIn(java.util.Collection<UUID> inspectionIds);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence where occurrence.inspectionId = :inspectionId")
  Optional<ServiceRequestOccurrence> findWithLockByInspectionId(
      @Param("inspectionId") UUID inspectionId);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence join occurrence.payment payment where payment.gatewayOrderCode = :payosOrderCode")
  Optional<ServiceRequestOccurrence> findByGatewayOrderCode(
      @Param("payosOrderCode") Long payosOrderCode);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence join occurrence.payment payment where payment.gatewayOrderCode = :orderCode")
  Optional<ServiceRequestOccurrence> findWithLockByGatewayOrderCode(
      @Param("orderCode") Long orderCode);

  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence join occurrence.payout payout where payout.payoutOrderCode = :payoutOrderCode")
  Optional<ServiceRequestOccurrence> findByPayoutOrderCode(
      @Param("payoutOrderCode") Long payoutOrderCode);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence join occurrence.payout payout where payout.payoutOrderCode = :payoutOrderCode")
  Optional<ServiceRequestOccurrence> findWithLockByPayoutOrderCode(
      @Param("payoutOrderCode") Long payoutOrderCode);

  // Decline preserves the occurrence link for reassignment and audit history.
  String RESERVED_OCCURRENCE =
      """
      occurrence.status = 'ASSIGNED'
      and not exists (
        select 1 from inspections inspection
        where inspection.id = occurrence.inspection_id
          and inspection.assignment_status = 'DECLINED'
      )
      """;

  @Query(
      nativeQuery = true,
      value =
          """
          select count(*) > 0 from service_request_occurrences occurrence
          where (occurrence.inspector_id = :inspectorId or occurrence.drone_id = :droneId)
            and occurrence.planned_start_at < :end and occurrence.planned_end_at > :start
            and
          """
              + RESERVED_OCCURRENCE)
  boolean hasScheduleConflict(
      @Param("inspectorId") UUID inspectorId,
      @Param("droneId") UUID droneId,
      @Param("start") java.time.Instant start,
      @Param("end") java.time.Instant end);

  @Query(
      nativeQuery = true,
      value =
          """
          select count(*) > 0 from service_request_occurrences occurrence
          where (occurrence.inspection_id is null or occurrence.inspection_id <> :excludeInspectionId)
            and (occurrence.inspector_id = :inspectorId or occurrence.drone_id = :droneId)
            and occurrence.planned_start_at < :end and occurrence.planned_end_at > :start
            and
          """
              + RESERVED_OCCURRENCE)
  boolean hasScheduleConflictExcludingInspection(
      @Param("inspectorId") UUID inspectorId,
      @Param("droneId") UUID droneId,
      @Param("start") java.time.Instant start,
      @Param("end") java.time.Instant end,
      @Param("excludeInspectionId") UUID excludeInspectionId);

  @Query(
      nativeQuery = true,
      value =
          """
          select occurrence.* from service_request_occurrences occurrence
          where (cast(:excludeInspectionId as uuid) is null
            or occurrence.inspection_id is distinct from :excludeInspectionId)
            and occurrence.planned_start_at < :to and occurrence.planned_end_at > :from
            and
          """
              + RESERVED_OCCURRENCE
              + "order by occurrence.planned_start_at asc")
  List<ServiceRequestOccurrence> findAssignedWindowsInRangeExcludingInspection(
      @Param("from") java.time.Instant from,
      @Param("to") java.time.Instant to,
      @Param("excludeInspectionId") UUID excludeInspectionId);

  @Query(
      """
      select o.id from ServiceRequestOccurrence o join o.payment p
      where p.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE
        and p.paymentDueAt >= :start and p.paymentDueAt < :end
      order by o.id
      """)
  List<UUID> findPaymentReminderIds(
      @Param("start") java.time.Instant start, @Param("end") java.time.Instant end);

  /**
   * Unpaid occurrences whose customer payment deadline has passed and that have not yet been
   * notified as overdue. Drives the daily overdue-warning job.
   */
  @Query(
      "select occurrence from ServiceRequestOccurrence occurrence join occurrence.payment payment "
          + "where payment.paymentStatus = com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE "
          + "and payment.paymentDueAt is not null "
          + "and payment.paymentDueAt < :now "
          + "and payment.paymentOverdueNotifiedAt is null")
  List<ServiceRequestOccurrence> findOverduePayments(@Param("now") java.time.Instant now);
}
