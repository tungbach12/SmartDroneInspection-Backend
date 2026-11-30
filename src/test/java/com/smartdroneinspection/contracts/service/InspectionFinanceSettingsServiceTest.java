package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.contracts.api.dto.response.InspectionFinanceSettingsResponse;
import com.smartdroneinspection.contracts.domain.InspectionFinanceSettings;
import com.smartdroneinspection.contracts.repository.InspectionFinanceSettingsRepository;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InspectionFinanceSettingsServiceTest {

  private InspectionFinanceSettingsRepository repository;
  private UserAccess users;
  private InspectionFinanceSettingsService service;

  @BeforeEach
  void setUp() {
    repository = mock(InspectionFinanceSettingsRepository.class);
    users = mock(UserAccess.class);
    service = new InspectionFinanceSettingsService(repository, users);
  }

  @Test
  void defaultsDepositRateToThirtyPercentWhenUnconfigured() {
    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(Optional.of(new ActiveUser(adminId, Set.of(Roles.ADMIN), "Admin")));
    when(repository.findCurrentSettings()).thenReturn(Optional.empty());

    InspectionFinanceSettingsResponse response = service.getSettings(adminId);

    assertThat(response.depositRate()).isEqualByComparingTo("30.00");
    assertThat(service.getCurrentDepositRate()).isEqualByComparingTo("30.00");
  }

  @Test
  void adminCanUpdateDepositRateAndOutOfRangeValuesAreRejected() {
    UUID adminId = UUID.randomUUID();
    UUID managerId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(Optional.of(new ActiveUser(adminId, Set.of(Roles.ADMIN), "Admin")));
    when(users.findActiveUser(managerId))
        .thenReturn(Optional.of(new ActiveUser(managerId, Set.of(Roles.MANAGER), "Mgr")));
    when(repository.findCurrentSettings()).thenReturn(Optional.empty());
    when(repository.saveAndFlush(any(InspectionFinanceSettings.class)))
        .thenAnswer(inv -> inv.getArgument(0));

    InspectionFinanceSettingsResponse updated =
        service.updateSettings(
            adminId,
            new BigDecimal("15.00"),
            new BigDecimal("10.00"),
            new BigDecimal("10.00"),
            new BigDecimal("2000000.00"),
            new BigDecimal("25.00"));

    assertThat(updated.depositRate()).isEqualByComparingTo("25.00");

    assertThatThrownBy(
            () ->
                service.updateSettings(
                    adminId,
                    new BigDecimal("15.00"),
                    new BigDecimal("10.00"),
                    new BigDecimal("10.00"),
                    new BigDecimal("2000000.00"),
                    new BigDecimal("101.00")))
        .isInstanceOf(IllegalArgumentException.class);

    assertThatThrownBy(
            () ->
                service.updateSettings(
                    managerId,
                    new BigDecimal("15.00"),
                    new BigDecimal("10.00"),
                    new BigDecimal("10.00"),
                    new BigDecimal("2000000.00"),
                    new BigDecimal("20.00")))
        .isInstanceOf(BusinessException.class);
  }
}
