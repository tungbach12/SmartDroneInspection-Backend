package com.smartdroneinspection.inspections.api.dto.request;

import jakarta.validation.constraints.Size;

/** Assigns or clears the inspection-item category on a single evidence capture. */
public record UpdateEvidenceCategoryRequest(@Size(max = 300) String inspectionItem) {}
