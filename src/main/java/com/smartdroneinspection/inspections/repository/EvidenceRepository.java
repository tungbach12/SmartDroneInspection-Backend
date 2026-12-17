package com.smartdroneinspection.inspections.repository;

import com.smartdroneinspection.inspections.domain.Evidence;
import com.smartdroneinspection.inspections.domain.enums.EvidenceProcessingStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EvidenceRepository
    extends JpaRepository<Evidence, UUID>, JpaSpecificationExecutor<Evidence> {

  Optional<Evidence> findFirstByInspectionIdAndFileNameOrderByCreatedAtAsc(
      UUID inspectionId, String fileName);

  List<Evidence> findByInspectionIdOrderByCreatedAtAsc(UUID inspectionId);

  List<Evidence> findByInspectionIdAndIsDeletedFalseOrderByCreatedAtAsc(UUID inspectionId);

  boolean existsByInspectionIdAndIsDeletedFalse(UUID inspectionId);

  List<Evidence> findByInspectionIdAndFieldSessionIdAndIsDeletedFalseOrderByCreatedAtAsc(
      UUID inspectionId, UUID fieldSessionId);

  boolean existsByInspectionIdAndFieldSessionIdAndIsDeletedFalse(
      UUID inspectionId, UUID fieldSessionId);

  Optional<Evidence> findByIdAndInspectionId(UUID id, UUID inspectionId);

  Page<Evidence> findByInspectionId(UUID inspectionId, Pageable pageable);

  Page<Evidence> findByInspectionIdAndIsDeletedFalse(UUID inspectionId, Pageable pageable);

  Page<Evidence> findByInspectionIdAndIsDeletedTrue(UUID inspectionId, Pageable pageable);

  @Query(
      "select e from Evidence e where e.isDeleted = false and (e.processingStatus ="
          + " :pendingStatus or (e.processingStatus = :processingStatus and e.processingLockedAt"
          + " < :staleBefore)) order by e.createdAt asc")
  List<Evidence> findDueForProcessing(
      @Param("pendingStatus") EvidenceProcessingStatus pendingStatus,
      @Param("processingStatus") EvidenceProcessingStatus processingStatus,
      @Param("staleBefore") Instant staleBefore,
      Pageable pageable);

  @Modifying
  @Query(
      "update Evidence e set e.processingStatus = :processingStatus, e.processingAttempts ="
          + " e.processingAttempts + 1, e.processingLockedAt = :now where e.id = :id and"
          + " e.isDeleted = false and (e.processingStatus = :pendingStatus or"
          + " (e.processingStatus = :processingStatus and e.processingLockedAt < :staleBefore))")
  int claimForProcessing(
      @Param("id") UUID id,
      @Param("pendingStatus") EvidenceProcessingStatus pendingStatus,
      @Param("processingStatus") EvidenceProcessingStatus processingStatus,
      @Param("now") Instant now,
      @Param("staleBefore") Instant staleBefore);

  @Query(
      "select e from Evidence e join Inspection i on i.id = e.inspectionId where e.id = :id and"
          + " i.ownerCustomerId = :ownerCustomerId")
  Optional<Evidence> findOwnedByCustomer(
      @Param("id") UUID id, @Param("ownerCustomerId") UUID ownerCustomerId);

  long countByInspectionId(UUID inspectionId);

  @Query(
      "select max(e.createdAt) as latestCreatedAt "
          + "from Evidence e where e.inspectionId = :inspectionId")
  EvidenceSummary summarizeInspectionEvidence(@Param("inspectionId") UUID inspectionId);

  @Query(
      "select max(e.createdAt) as latestCreatedAt from Evidence e"
          + " where e.inspectionId = :inspectionId and e.isDeleted = false")
  EvidenceSummary summarizeActiveInspectionEvidence(@Param("inspectionId") UUID inspectionId);

  interface EvidenceSummary {
    Instant getLatestCreatedAt();

    default Instant getLatestRetiredAt() {
      return null;
    }
  }

  long countByInspectionIdAndIsDeletedFalse(UUID inspectionId);

  long countByInspectionIdAndIsDeletedTrue(UUID inspectionId);
}
