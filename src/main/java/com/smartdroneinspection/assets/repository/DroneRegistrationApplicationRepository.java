package com.smartdroneinspection.assets.repository;

import com.smartdroneinspection.assets.domain.DroneRegistrationApplication;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.repository.query.Param;

public interface DroneRegistrationApplicationRepository
    extends JpaRepository<DroneRegistrationApplication, UUID> {
  List<DroneRegistrationApplication> findAllByInspectorUserId(UUID inspectorId);

  record Resubmission(UUID applicationId, Instant submittedAt) {}

  @NativeQuery(
      """
      SELECT aggregate_id, max(created_at)
      FROM audit_events
      WHERE aggregate_id IN (:ids)
        AND action = 'DRONE_REGISTRATION_RESUBMITTED' AND after_status = 'SUCCESS'
      GROUP BY aggregate_id
      """)
  List<Resubmission> latestResubmissions(@Param("ids") List<UUID> ids);

  List<DroneRegistrationApplication> findAllByStatusOrderByCreatedAtAsc(String status);

  List<DroneRegistrationApplication> findAllByStatusInOrderByReviewedAtDesc(List<String> statuses);

  Optional<DroneRegistrationApplication> findByIdAndStatus(UUID id, String status);

  boolean existsBySerialNumberIgnoreCaseAndStatus(String serialNumber, String status);

  boolean existsBySerialNumberIgnoreCaseAndStatusAndIdNot(
      String serialNumber, String status, UUID id);
}
