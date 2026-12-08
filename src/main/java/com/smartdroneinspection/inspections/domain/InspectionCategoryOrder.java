package com.smartdroneinspection.inspections.domain;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Canonical normalization and ordering rules for MF3 evidence and report categories.
 *
 * <p>Evidence and findings are ordered first by the inspection's planned {@code inspectionItems}
 * list, followed alphabetically by any custom categories outside that list, with uncategorized
 * items ({@code null}) placed last. Within each category, relative chronological order is
 * preserved.
 */
public final class InspectionCategoryOrder {

  public static final String UNCATEGORIZED_SENTINEL = "__UNCATEGORIZED__";
  public static final int MAX_CATEGORY_LENGTH = 300;

  private InspectionCategoryOrder() {}

  /** Normalizes a raw category string, collapsing blank or sentinel values to {@code null}. */
  public static String normalizeCategory(String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    if (trimmed.isEmpty() || UNCATEGORIZED_SENTINEL.equalsIgnoreCase(trimmed)) {
      return null;
    }
    return trimmed;
  }

  /**
   * Returns true when {@code filter} explicitly asks for uncategorized records rather than a named
   * category.
   */
  public static boolean isUncategorizedFilter(String filter) {
    return filter != null && UNCATEGORIZED_SENTINEL.equalsIgnoreCase(filter.trim());
  }

  /**
   * Resolves the canonical position of {@code category} within {@code inspectionItems}, returning
   * {@code Integer.MAX_VALUE - 1} for custom values and {@code Integer.MAX_VALUE} for
   * uncategorized.
   */
  public static int rankCategory(String category, List<String> inspectionItems) {
    String normalized = normalizeCategory(category);
    if (normalized == null) {
      return Integer.MAX_VALUE;
    }
    if (inspectionItems != null) {
      for (int i = 0; i < inspectionItems.size(); i++) {
        String candidate = normalizeCategory(inspectionItems.get(i));
        if (candidate != null && candidate.equalsIgnoreCase(normalized)) {
          return i;
        }
      }
    }
    return Integer.MAX_VALUE - 1;
  }

  /** Builds a stable comparator sorting items by canonical inspection-item order. */
  public static <T> Comparator<T> comparator(
      List<String> inspectionItems, Function<T, String> categoryExtractor) {
    return (a, b) -> {
      String catA = normalizeCategory(categoryExtractor.apply(a));
      String catB = normalizeCategory(categoryExtractor.apply(b));
      int rankA = rankCategory(catA, inspectionItems);
      int rankB = rankCategory(catB, inspectionItems);
      if (rankA != rankB) {
        return Integer.compare(rankA, rankB);
      }
      if (rankA == Integer.MAX_VALUE - 1 && catA != null && catB != null) {
        return catA.toLowerCase(Locale.ROOT).compareTo(catB.toLowerCase(Locale.ROOT));
      }
      return 0;
    };
  }
}
