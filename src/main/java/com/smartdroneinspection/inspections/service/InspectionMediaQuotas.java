package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.inspections.api.dto.response.ItemEvidenceProgress;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.repository.EvidenceRepository;
import com.smartdroneinspection.shared.exception.BusinessException;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;

final class InspectionMediaQuotas {
  private InspectionMediaQuotas() {}

  static List<ItemEvidenceProgress> progress(Inspection inspection, EvidenceRepository repository) {
    var requirements = inspection.getInspectionItemRequirements();
    if (requirements.isEmpty()) {
      return List.of();
    }
    var evidence =
        repository.findByInspectionIdAndIsDeletedFalseOrderByCreatedAtAsc(inspection.getId());
    return requirements.stream()
        .map(
            item -> {
              var matching =
                  evidence.stream()
                      .filter(file -> item.itemLabel().equalsIgnoreCase(file.getInspectionItem()))
                      .toList();
              long photos =
                  matching.stream()
                      .filter(
                          file ->
                              file.getContentType() != null
                                  && file.getContentType().startsWith("image/"))
                      .count();
              long videos =
                  matching.stream()
                      .filter(
                          file ->
                              file.getContentType() != null
                                  && file.getContentType().startsWith("video/"))
                      .count();
              return new ItemEvidenceProgress(
                  item.itemLabel(),
                  item.minPhotos(),
                  item.minVideos(),
                  photos,
                  videos,
                  photos >= item.minPhotos() && videos >= item.minVideos());
            })
        .toList();
  }

  static void requireMet(Inspection inspection, EvidenceRepository repository) {
    if (inspection.getInspectionItemRequirements().stream()
        .noneMatch(item -> item.minPhotos() > 0 || item.minVideos() > 0)) {
      return;
    }
    String missing =
        progress(inspection, repository).stream()
            .filter(item -> !item.met())
            .map(
                item ->
                    "%s (%d photos, %d videos missing)"
                        .formatted(
                            item.itemLabel(),
                            Math.max(0, item.minPhotos() - item.uploadedPhotos()),
                            Math.max(0, item.minVideos() - item.uploadedVideos())))
            .collect(Collectors.joining("; "));
    if (!missing.isEmpty()) {
      throw new BusinessException(HttpStatus.CONFLICT, "ITEM_MEDIA_QUOTA_UNMET", missing);
    }
  }
}
