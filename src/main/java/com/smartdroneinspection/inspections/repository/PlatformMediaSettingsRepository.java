package com.smartdroneinspection.inspections.repository;

import com.smartdroneinspection.inspections.domain.PlatformMediaSettings;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformMediaSettingsRepository
    extends JpaRepository<PlatformMediaSettings, UUID> {

  Optional<PlatformMediaSettings> findFirstByOrderByUpdatedAtDesc();
}
