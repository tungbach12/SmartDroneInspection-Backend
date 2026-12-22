package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;

/** Negative offsets are before the deadline, zero is the due date, positive offsets are overdue. */
public record PaymentPolicy(
    @NotNull @Min(0) @Max(365) Integer advanceDays,
    @NotNull @Min(1) @Max(365) Integer planDays,
    @NotNull @Min(1) @Max(365) Integer restrictionDays,
    @NotNull @Size(max = 731) List<@Valid @NotNull Reminder> reminders) {
  public record Reminder(
      @NotNull @Min(-365) @Max(365) Integer offset,
      @NotNull Boolean enabled,
      @NotEmpty Set<@NotNull String> roles) {}

  public static PaymentPolicy defaults() {
    var customer = Set.of(Roles.CUSTOMER);
    var both = Set.of(Roles.CUSTOMER, Roles.MANAGER);
    var internal = Set.of(Roles.MANAGER, Roles.ADMIN);
    return new PaymentPolicy(
        0,
        15,
        30,
        List.of(
            new Reminder(-3, true, customer), new Reminder(-1, true, customer),
            new Reminder(0, true, customer), new Reminder(1, true, both),
            new Reminder(3, true, both), new Reminder(7, true, Set.of(Roles.MANAGER)),
            new Reminder(15, true, internal), new Reminder(30, true, internal)));
  }

  public void validateRules() {
    if (planDays > restrictionDays)
      throw new BusinessException(
          HttpStatus.BAD_REQUEST,
          "COLLECTION_ORDER_INVALID",
          "The collection plan must start no later than the restriction.");
    var offsets = new HashSet<Integer>();
    for (var reminder : reminders) {
      if (!offsets.add(reminder.offset())
          || !Set.of(Roles.CUSTOMER, Roles.MANAGER, Roles.ADMIN).containsAll(reminder.roles()))
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "PAYMENT_REMINDER_INVALID",
            "Use distinct reminder dates and supported recipient roles.");
    }
  }

  public Set<String> recipients(int offset) {
    return reminders.stream()
        .filter(r -> r.enabled() && r.offset() == offset)
        .map(Reminder::roles)
        .findFirst()
        .orElse(Set.of());
  }

  boolean allowsAdvance(ServiceRequestOccurrence o, Instant now) {
    return o.isOverduePayoutAdvanceEligible(now)
        && PaymentDueExpiryService.daysOverdue(o, now) >= advanceDays;
  }
}
