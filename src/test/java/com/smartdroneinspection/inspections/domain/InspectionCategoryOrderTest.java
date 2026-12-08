package com.smartdroneinspection.inspections.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class InspectionCategoryOrderTest {

  private record Item(String name, String category) {}

  @Test
  void normalizeCategoryTrimsBlankAndSentinelToNull() {
    assertThat(InspectionCategoryOrder.normalizeCategory(null)).isNull();
    assertThat(InspectionCategoryOrder.normalizeCategory("   ")).isNull();
    assertThat(InspectionCategoryOrder.normalizeCategory("__UNCATEGORIZED__")).isNull();
    assertThat(InspectionCategoryOrder.normalizeCategory("  Curtain wall  "))
        .isEqualTo("Curtain wall");
  }

  @Test
  void comparatorOrdersPlannedItemsCaseInsensitivelyThenCustomAlphabeticallyThenUncategorized() {
    List<String> planned = List.of("Roof Deck", "Curtain Wall", "Balconies");
    List<Item> input =
        new ArrayList<>(
            List.of(
                new Item("unlinked-1", null),
                new Item("custom-zeta", "West Canopy"),
                new Item("balcony-1", "Balconies"),
                new Item("custom-alpha", "Access Stair"),
                new Item("curtain-1", "curtain wall"),
                new Item("unlinked-2", "  "),
                new Item("roof-1", "Roof Deck"),
                new Item("curtain-2", "Curtain Wall")));

    input.sort(InspectionCategoryOrder.comparator(planned, Item::category));

    assertThat(input)
        .extracting(Item::name)
        .containsExactly(
            "roof-1",
            "curtain-1",
            "curtain-2",
            "balcony-1",
            "custom-alpha",
            "custom-zeta",
            "unlinked-1",
            "unlinked-2");
  }
}
