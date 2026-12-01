package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.shared.api.InspectionLabelLookup;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Supplies asset display names for inspection notifications across modules. */
@Service
public class InspectionLabelLookupAdapter implements InspectionLabelLookup {

  private final InspectionRepository inspections;
  private final AssetRepository assets;

  public InspectionLabelLookupAdapter(InspectionRepository inspections, AssetRepository assets) {
    this.inspections = inspections;
    this.assets = assets;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<String> findAssetNameByInspectionId(UUID inspectionId) {
    if (inspectionId == null) {
      return Optional.empty();
    }
    Optional<UUID> assetId = inspections.findById(inspectionId).map(Inspection::getAssetId);
    if (assetId.isEmpty()) {
      return Optional.empty();
    }
    return assets
        .findById(assetId.get())
        .map(Asset::getName)
        .filter(name -> name != null && !name.isBlank())
        .map(String::trim);
  }
}
