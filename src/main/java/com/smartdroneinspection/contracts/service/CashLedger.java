package com.smartdroneinspection.contracts.service;

import static java.math.BigDecimal.ZERO;

import com.smartdroneinspection.contracts.api.dto.response.CashLedgerResponse;
import com.smartdroneinspection.contracts.api.dto.response.CashLedgerResponse.Movement;
import com.smartdroneinspection.contracts.api.dto.response.ContractDepositHistoryItemResponse;
import com.smartdroneinspection.contracts.api.dto.response.ManagerFinanceHistoryResponse;
import com.smartdroneinspection.contracts.api.dto.response.ManagerFinanceHistoryResponse.ManagerFinanceHistoryItem;
import com.smartdroneinspection.contracts.api.dto.response.ManagerFinanceHistoryResponse.ManagerFinanceSummary;
import com.smartdroneinspection.contracts.domain.ServiceRefund;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

final class CashLedger {
  private CashLedger() {}

  record ProofKey(UUID occurrenceId, String kind, String reference) {}

  private static boolean any(String value) {
    return value == null || value.isBlank() || "ALL".equalsIgnoreCase(value);
  }

  private static boolean matches(
      Movement row,
      Map<String, String> filters,
      LocalDate from,
      LocalDate to,
      BigDecimal min,
      BigDecimal max) {
    var item = row.item();
    var dep = row.deposit();
    String kind = filters.get("kind"),
        status = filters.get("status"),
        method = filters.get("method");
    if (!any(kind)
        && !kind.equals(row.kind())
        && !(kind.equals("IN") && row.incoming())
        && !(kind.equals("OUT") && !row.incoming())
        && !(kind.equals("DISBURSED") && Set.of("PAYOUT", "ADVANCE").contains(row.kind())))
      return false;
    if (!any(status)
        && !(status.equals("REFUNDED") && row.kind().equals("REFUND"))
        && !(status.equals("PAID_ONLY")
            && row.incoming()
            && (item == null || item.refundedAmount().signum() == 0))) return false;
    if (!any(method) && !method.equalsIgnoreCase(row.method())) return false;
    if (from != null || to != null) {
      if (row.at() == null) return false;
      var day = row.at().atZone(PaymentDueExpiryService.VN).toLocalDate();
      if ((from != null && day.isBefore(from)) || (to != null && day.isAfter(to))) return false;
    }
    var amount = row.amount().abs();
    if ((min != null && amount.compareTo(min) < 0) || (max != null && amount.compareTo(max) > 0))
      return false;
    var proof = filters.get("proof");
    if (!any(proof) && (row.incoming() || row.hasProof() != proof.equals("YES"))) return false;
    String search = filters.getOrDefault("search", "").trim().toLowerCase(Locale.ROOT);
    if (search.isEmpty()) return true;
    String labels =
        item == null
            ? String.join(
                " ",
                dep.assetName(),
                dep.customerName(),
                dep.requestDescription(),
                dep.receiptFileName())
            : String.join(
                " ",
                item.assetName(),
                item.customerName(),
                item.inspectorName(),
                item.requestDescription(),
                "#" + item.occurrenceIndex());
    return (labels + " " + row.requestId() + " " + row.reference() + " " + row.method())
        .toLowerCase(Locale.ROOT)
        .contains(search);
  }

  static CashLedgerResponse build(
      List<ServiceRequestOccurrence> occurrences,
      List<ManagerFinanceHistoryItem> items,
      List<ContractDepositHistoryItemResponse> deposits,
      Set<ProofKey> proofs,
      Map<String, String> filters,
      int page,
      int size) {
    var all = new ArrayList<Movement>();
    for (var d : deposits)
      all.add(
          new Movement(
              "DEPOSIT",
              d.confirmedAt(),
              d.reference(),
              d.depositMethod(),
              d.amount(),
              null,
              d,
              false));
    for (int i = 0; i < items.size(); i++) {
      var item = items.get(i);
      var occurrence = occurrences.get(i);
      if (!Objects.equals(item.occurrenceId(), occurrence.getId()))
        throw new IllegalStateException("Mismatched occurrence");
      if (item.settlementPaidAmount().signum() > 0)
        all.add(
            new Movement(
                "SETTLEMENT",
                item.paymentConfirmedAt(),
                item.paymentReference(),
                item.paymentMethod(),
                item.settlementPaidAmount(),
                item,
                null,
                false));
      if ("PAID".equals(item.payoutStatus()) || item.payoutAdvanced()) {
        var paid =
            occurrence.getFinalPayoutAmount() != null
                ? occurrence.getFinalPayoutAmount()
                : item.payoutAdvanceAmount();
        if (paid.signum() > 0)
          all.add(
              new Movement(
                  item.payoutAdvanced() ? "ADVANCE" : "PAYOUT",
                  item.payoutRecordedAt(),
                  item.payoutReference(),
                  "MANUAL_WIRE",
                  paid.negate(),
                  item,
                  null,
                  proofs.contains(
                      new ProofKey(item.occurrenceId(), "PAYOUT", item.payoutReference()))));
      }
      for (var refund : occurrence.getRefunds()) {
        if (refund.getStatus() != ServiceRefund.RefundStatus.COMPLETED
            || refund.getCompletedAt() == null) continue;
        all.add(
            new Movement(
                "REFUND",
                refund.getCompletedAt(),
                refund.getReference(),
                "MANUAL_WIRE",
                refund.getAmount().negate(),
                item,
                null,
                proofs.contains(
                    new ProofKey(item.occurrenceId(), "REFUND", refund.getReference()))));
      }
    }
    LocalDate from = date(filters.get("from")), to = date(filters.get("to"));
    BigDecimal min = number(filters.get("min")), max = number(filters.get("max"));
    Comparator<Movement> order =
        switch (filters.getOrDefault("sort", "DATE_DESC")) {
          case "DATE_ASC" ->
              Comparator.comparing(Movement::at, Comparator.nullsLast(Comparator.naturalOrder()));
          case "AMOUNT_DESC" -> Comparator.comparing((Movement x) -> x.amount().abs()).reversed();
          case "SECONDARY_DESC" ->
              Comparator.comparing(
                      (Movement x) ->
                          x.kind().equals("SETTLEMENT") ? x.item().netCommissionAmount() : ZERO)
                  .reversed();
          default ->
              Comparator.comparing(Movement::at, Comparator.nullsLast(Comparator.reverseOrder()));
        };
    var rows =
        all.stream()
            .filter(r -> matches(r, filters, from, to, min, max))
            .sorted(
                order
                    .thenComparing(Movement::requestId)
                    .thenComparing(Movement::kind)
                    .thenComparing(x -> String.valueOf(x.reference()))
                    .thenComparing(x -> x.item() == null ? x.requestId() : x.item().occurrenceId()))
            .toList();

    BigDecimal base = ZERO,
        deposit = ZERO,
        balance = ZERO,
        commission = ZERO,
        refunds = ZERO,
        paid = ZERO,
        advance = ZERO;
    long count = 0;
    for (var row : rows) {
      var x = row.item();
      if (row.incoming()) count++;
      switch (row.kind()) {
        case "DEPOSIT" -> deposit = deposit.add(row.amount());
        case "SETTLEMENT" -> {
          balance = balance.add(row.amount());
          base = base.add(x.totalContractValue().subtract(x.refundedAmount()).max(ZERO));
          commission = commission.add(x.netCommissionAmount());
        }
        case "REFUND" -> refunds = refunds.subtract(row.amount());
        case "ADVANCE", "PAYOUT" -> {
          paid = paid.subtract(row.amount());
          advance =
              advance.add(
                  x.payoutAdvanceAmount().subtract(x.payoutAdvanceRecoveredAmount()).max(ZERO));
        }
        default -> throw new IllegalStateException("Unknown movement");
      }
    }
    boolean filtered =
        List.of("kind", "status", "method", "proof").stream().anyMatch(k -> !any(filters.get(k)))
            || !filters.getOrDefault("search", "").isBlank()
            || min != null
            || max != null
            || from != null
            || to != null;
    BigDecimal gross = deposit.add(balance);
    var summary =
        filtered
            ? new ManagerFinanceSummary(
                "VND",
                count,
                gross,
                refunds,
                gross.subtract(refunds),
                commission,
                paid,
                paid,
                ZERO,
                deposit,
                balance,
                advance)
            : ManagerFinanceHistoryResponse.summarize(occurrences, deposits);
    var counts =
        all.stream()
            .collect(
                java.util.stream.Collectors.groupingBy(
                    Movement::kind, java.util.stream.Collectors.counting()));
    counts.put("ALL", (long) all.size());
    var methods =
        all.stream().map(Movement::method).filter(Objects::nonNull).distinct().sorted().toList();
    return new CashLedgerResponse(
        summary,
        base,
        counts,
        methods,
        rows.stream().skip((long) page * size).limit(size).toList(),
        rows.size(),
        page,
        size);
  }

  private static BigDecimal number(String raw) {
    return raw == null || raw.isBlank() ? null : new BigDecimal(raw);
  }

  private static LocalDate date(String raw) {
    return raw == null || raw.isBlank() ? null : LocalDate.parse(raw);
  }
}
