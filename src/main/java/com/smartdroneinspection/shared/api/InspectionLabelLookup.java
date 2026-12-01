package com.smartdroneinspection.shared.api;

import java.util.Optional;
import java.util.UUID;

/** Resolves human-readable asset labels for inspection or occurrence notifications. */
public interface InspectionLabelLookup {

  Optional<String> findAssetNameByInspectionId(UUID inspectionId);
}
