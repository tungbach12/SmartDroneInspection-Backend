package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.service.PaymentPolicy.Reminder;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

class PaymentPolicyTest {
  @Test
  void signedOffsetsAndDisabledDatesSurviveJsonStorage() {
    var policy =
        new PaymentPolicy(
            2,
            8,
            22,
            List.of(
                new Reminder(-5, true, Set.of("MANAGER")),
                new Reminder(0, true, Set.of("ADMIN")),
                new Reminder(5, false, Set.of("CUSTOMER"))));
    policy.validateRules();
    var json = JsonMapper.shared();
    var restored = json.readValue(json.writeValueAsString(policy), PaymentPolicy.class);
    assertThat(restored).isEqualTo(policy);
    assertThat(restored.recipients(-5)).containsExactly("MANAGER");
    assertThat(restored.recipients(0)).containsExactly("ADMIN");
    assertThat(restored.recipients(5)).isEmpty();
    assertThat(restored.recipients(22)).isEmpty();
  }

  @Test
  void rejectsDuplicateOffsetsUnsupportedRecipientsAndReversedThresholds() {
    var r = new Reminder(4, true, Set.of("CUSTOMER"));
    assertThatThrownBy(() -> new PaymentPolicy(0, 5, 7, List.of(r, r)).validateRules())
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(
            () ->
                new PaymentPolicy(0, 5, 7, List.of(new Reminder(1, true, Set.of("INSPECTOR"))))
                    .validateRules())
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> new PaymentPolicy(0, 8, 7, List.of()).validateRules())
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void managerCannotReadOrChangeAdminPolicy() {
    var users = mock(UserAccess.class);
    var jdbc = mock(JdbcTemplate.class);
    var id = UUID.randomUUID();
    when(users.findActiveUser(id))
        .thenReturn(Optional.of(new UserAccess.ActiveUser(id, Set.of("MANAGER"))));
    var service = new PaymentPolicyService(jdbc, users);
    assertThatThrownBy(() -> service.settings(id)).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> service.save(id, PaymentPolicy.defaults(), null))
        .isInstanceOf(BusinessException.class);
    verifyNoInteractions(jdbc);
  }

  @Test
  void advancesUsePolicyEvenWithNoReminders() {
    var policy = new PaymentPolicy(3, 10, 20, List.of());
    var o = mock(ServiceRequestOccurrence.class);
    when(o.getPaymentDueAt()).thenReturn(Instant.parse("2026-12-01T11:00:00Z"));
    when(o.getRemainingBalanceDue()).thenReturn(BigDecimal.TEN);
    when(o.isPaymentOverdue(any())).thenReturn(true);
    when(o.isOverduePayoutAdvanceEligible(any())).thenReturn(true);
    assertThat(policy.allowsAdvance(o, Instant.parse("2026-12-03T16:59:59Z"))).isFalse();
    assertThat(policy.allowsAdvance(o, Instant.parse("2026-12-03T17:00:00Z"))).isTrue();
    when(o.isOverduePayoutAdvanceEligible(any())).thenReturn(false);
    assertThat(policy.allowsAdvance(o, Instant.parse("2026-12-03T17:00:00Z"))).isFalse();
  }
}
