package com.smartdroneinspection.assets.repository;

import com.smartdroneinspection.assets.domain.AirspaceZone;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AirspaceZoneRepository extends JpaRepository<AirspaceZone, UUID> {

  List<AirspaceZone> findByActiveTrueOrderByCodeAsc();

  Optional<AirspaceZone> findByCodeIgnoreCase(String code);
}
