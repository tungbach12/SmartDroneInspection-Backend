package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.contracts.api.dto.request.IssueServiceQuoteRequest.QuoteLineItemInput;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestQuoteResponse.AssetQuoteBreakdownResponse;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuoteItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Computes per-asset and shared-fee quote allocations with exact cycle reconciliation. */
final class PerAssetQuotePricing {

  private PerAssetQuotePricing() {}

  private record LineEntry(UUID assetId, BigDecimal lineTotal) {}

  record AllocationSummary(
      boolean perAssetPricing,
      BigDecimal cycleTotalVnd,
      Map<UUID, BigDecimal> perAssetTotals,
      List<AssetQuoteBreakdownResponse> breakdowns) {}

  static AllocationSummary summarizeItems(
      List<UUID> buildingIds,
      List<ServiceRequestQuoteItem> items,
      Map<UUID, Asset> assetMap,
      BigDecimal fallbackUnitPrice) {
    List<LineEntry> entries =
        items == null
            ? List.of()
            : items.stream()
                .map(item -> new LineEntry(item.getAssetId(), item.getLineTotalVnd()))
                .toList();
    return allocate(buildingIds, entries, assetMap, fallbackUnitPrice);
  }

  static AllocationSummary summarizeInputs(
      List<UUID> buildingIds, List<QuoteLineItemInput> inputs, BigDecimal fallbackUnitPrice) {
    List<LineEntry> entries =
        inputs == null
            ? List.of()
            : inputs.stream()
                .map(item -> new LineEntry(item.assetId(), item.lineTotalVnd()))
                .toList();
    return allocate(buildingIds, entries, Map.of(), fallbackUnitPrice);
  }

  private static AllocationSummary allocate(
      List<UUID> buildingIds,
      List<LineEntry> entries,
      Map<UUID, Asset> assetMap,
      BigDecimal fallbackUnitPrice) {
    List<UUID> orderedIds = buildingIds == null ? List.of() : buildingIds;
    boolean perAsset = entries.stream().anyMatch(entry -> entry.assetId() != null);
    Map<UUID, BigDecimal> totals = new LinkedHashMap<>();

    if (!perAsset) {
      BigDecimal perOccurrence =
          fallbackUnitPrice != null
              ? fallbackUnitPrice.setScale(2, RoundingMode.HALF_UP)
              : entries.stream()
                  .map(LineEntry::lineTotal)
                  .reduce(BigDecimal.ZERO, BigDecimal::add)
                  .setScale(2, RoundingMode.HALF_UP);
      for (UUID buildingId : orderedIds) {
        if (buildingId != null) {
          totals.put(buildingId, perOccurrence);
        }
      }
      BigDecimal cycleTotal =
          perOccurrence
              .multiply(BigDecimal.valueOf(Math.max(1, orderedIds.size())))
              .setScale(2, RoundingMode.HALF_UP);
      return new AllocationSummary(false, cycleTotal, Map.copyOf(totals), List.of());
    }

    Map<UUID, BigDecimal> directByAsset = new LinkedHashMap<>();
    Map<UUID, Integer> countByAsset = new LinkedHashMap<>();
    for (UUID buildingId : orderedIds) {
      if (buildingId != null) {
        directByAsset.put(buildingId, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        countByAsset.put(buildingId, 0);
      }
    }

    BigDecimal directSum = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    BigDecimal sharedSum = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    for (LineEntry entry : entries) {
      if (entry.assetId() != null) {
        directByAsset.merge(entry.assetId(), entry.lineTotal(), BigDecimal::add);
        countByAsset.merge(entry.assetId(), 1, Integer::sum);
        directSum = directSum.add(entry.lineTotal());
      } else {
        sharedSum = sharedSum.add(entry.lineTotal());
      }
    }

    List<AssetQuoteBreakdownResponse> breakdowns = new ArrayList<>(orderedIds.size());
    BigDecimal allocatedSharedSoFar = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    for (int i = 0; i < orderedIds.size(); i++) {
      UUID buildingId = orderedIds.get(i);
      BigDecimal direct = directByAsset.getOrDefault(buildingId, BigDecimal.ZERO);
      BigDecimal sharedShare = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      if (sharedSum.signum() > 0) {
        if (i == orderedIds.size() - 1) {
          sharedShare =
              sharedSum
                  .subtract(allocatedSharedSoFar)
                  .max(BigDecimal.ZERO)
                  .setScale(2, RoundingMode.HALF_UP);
        } else if (directSum.signum() > 0) {
          sharedShare =
              sharedSum
                  .multiply(direct)
                  .divide(directSum, 0, RoundingMode.HALF_UP)
                  .setScale(2, RoundingMode.HALF_UP);
          if (allocatedSharedSoFar.add(sharedShare).compareTo(sharedSum) > 0) {
            sharedShare =
                sharedSum
                    .subtract(allocatedSharedSoFar)
                    .max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
          }
        } else {
          sharedShare =
              sharedSum
                  .divide(BigDecimal.valueOf(orderedIds.size()), 0, RoundingMode.HALF_UP)
                  .setScale(2, RoundingMode.HALF_UP);
        }
        allocatedSharedSoFar = allocatedSharedSoFar.add(sharedShare);
      }
      BigDecimal buildingTotal = direct.add(sharedShare).setScale(2, RoundingMode.HALF_UP);
      totals.put(buildingId, buildingTotal);
      Asset asset = assetMap == null ? null : assetMap.get(buildingId);
      breakdowns.add(
          new AssetQuoteBreakdownResponse(
              buildingId,
              asset != null ? asset.getName() : null,
              asset != null ? asset.getCode() : null,
              direct.setScale(2, RoundingMode.HALF_UP),
              sharedShare,
              buildingTotal,
              countByAsset.getOrDefault(buildingId, 0)));
    }

    BigDecimal cycleTotal = directSum.add(sharedSum).setScale(2, RoundingMode.HALF_UP);
    return new AllocationSummary(true, cycleTotal, Map.copyOf(totals), List.copyOf(breakdowns));
  }
}
