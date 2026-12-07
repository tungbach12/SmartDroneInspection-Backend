package com.smartdroneinspection.contracts.repository;

import com.smartdroneinspection.contracts.domain.ServiceRequestQuoteItem;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceRequestQuoteItemRepository
    extends JpaRepository<ServiceRequestQuoteItem, UUID> {

  List<ServiceRequestQuoteItem> findByQuoteIdOrderBySortOrderAsc(UUID quoteId);

  void deleteByQuoteId(UUID quoteId);
}
