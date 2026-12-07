package com.smartdroneinspection.contracts.repository;

import com.smartdroneinspection.contracts.domain.ServiceRequestAsset;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceRequestAssetRepository extends JpaRepository<ServiceRequestAsset, UUID> {

  List<ServiceRequestAsset> findByRequestIdOrderBySortOrderAsc(UUID requestId);

  List<ServiceRequestAsset> findByRequestIdInOrderBySortOrderAsc(List<UUID> requestIds);

  void deleteByRequestId(UUID requestId);
}
