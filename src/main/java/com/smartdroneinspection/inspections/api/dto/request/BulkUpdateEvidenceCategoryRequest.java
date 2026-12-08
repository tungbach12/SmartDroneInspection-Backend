package com.smartdroneinspection.inspections.api.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Bulk-assigns or clears the inspection-item category across up to 100 evidence captures. */
public record BulkUpdateEvidenceCategoryRequest(
    @NotEmpty @Size(max = 100) List<UUID> evidenceIds, @Size(max = 300) String inspectionItem) {}
