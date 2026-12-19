package com.smartdroneinspection.users.repository;

import com.smartdroneinspection.users.domain.InspectorAssignmentPause;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InspectorAssignmentPauseRepository
    extends JpaRepository<InspectorAssignmentPause, UUID> {}
