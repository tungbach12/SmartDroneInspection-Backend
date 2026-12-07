package com.smartdroneinspection.inspections.api.dto.response;

import java.util.List;

/** Paginated flight sortie logs for platform administrators. */
public record AdminFlightLogPageResponse(
    List<AdminFlightLogResponse> items, int page, int size, long totalElements, int totalPages) {

  public AdminFlightLogPageResponse {
    items = items == null ? List.of() : List.copyOf(items);
  }
}
