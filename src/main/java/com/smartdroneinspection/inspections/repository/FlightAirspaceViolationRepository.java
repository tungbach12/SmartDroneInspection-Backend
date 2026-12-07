package com.smartdroneinspection.inspections.repository;

import com.smartdroneinspection.inspections.domain.FlightAirspaceViolation;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FlightAirspaceViolationRepository
    extends JpaRepository<FlightAirspaceViolation, UUID> {

  List<FlightAirspaceViolation> findByFieldSessionIdOrderByDetectedAtDesc(UUID fieldSessionId);

  List<FlightAirspaceViolation> findByInspectionIdOrderByDetectedAtDesc(UUID inspectionId);
}
