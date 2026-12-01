package com.smartdroneinspection.notifications.service;

import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.shared.api.InspectionContractSyncPort;
import com.smartdroneinspection.shared.api.InspectionLabelLookup;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.springframework.dao.DataIntegrityViolationException;

/** Formatting and deduplicated persistence helpers shared across notification services. */
final class NotificationText {

  private static final DecimalFormatSymbols US_SYMBOLS =
      DecimalFormatSymbols.getInstance(Locale.US);

  private NotificationText() {}

  static String bilingual(String vi, String en) {
    return sanitizePart(vi) + " | " + sanitizePart(en);
  }

  static String sanitizePart(String text) {
    if (text == null) {
      return "";
    }
    return text.replace(" | ", " - ").trim();
  }

  static String safeOrFallback(String value, String fallback) {
    return value != null && !value.isBlank() ? sanitizePart(value) : fallback;
  }

  static String formatAmount(BigDecimal amount, String currency) {
    String unit = currency != null && !currency.isBlank() ? currency.trim() : "VND";
    if (amount == null) {
      return "0 " + unit;
    }
    DecimalFormat formatter = new DecimalFormat("#,##0.##", US_SYMBOLS);
    return formatter.format(amount) + " " + unit;
  }

  static String resolveInspectionAssetName(
      UUID inspectionId,
      Optional<InspectionLabelLookup> labelLookup,
      Optional<InspectionContractSyncPort> contractSyncPort) {
    if (inspectionId == null) {
      return null;
    }
    if (labelLookup != null && labelLookup.isPresent()) {
      String directName =
          labelLookup
              .get()
              .findAssetNameByInspectionId(inspectionId)
              .map(name -> safeOrFallback(name, null))
              .filter(name -> name != null && !name.isBlank())
              .orElse(null);
      if (directName != null) {
        return directName;
      }
    }
    if (contractSyncPort != null && contractSyncPort.isPresent()) {
      return contractSyncPort
          .get()
          .findLinkedRequestInfo(inspectionId)
          .map(InspectionContractSyncPort.LinkedRequestInfo::assetName)
          .map(name -> safeOrFallback(name, null))
          .filter(name -> name != null && !name.isBlank())
          .orElse(null);
    }
    return null;
  }

  static void saveWithDeduplication(
      NotificationRepository repository,
      Notification notification,
      String deduplicationKey,
      Logger log) {
    if (deduplicationKey != null && repository.existsByDeduplicationKey(deduplicationKey)) {
      log.debug("Duplicate notification ignored for key {}", deduplicationKey);
      return;
    }
    try {
      repository.saveAndFlush(notification);
    } catch (DataIntegrityViolationException ex) {
      log.info("Duplicate notification ignored by constraint on key {}", deduplicationKey);
    }
  }
}
