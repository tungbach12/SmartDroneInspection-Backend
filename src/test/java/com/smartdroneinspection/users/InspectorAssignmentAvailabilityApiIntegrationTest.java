package com.smartdroneinspection.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class InspectorAssignmentAvailabilityApiIntegrationTest {
  private static final String PATH = "/api/v1/users/me/assignment-availability";

  @Autowired WebApplicationContext context;
  @Autowired UserRepository users;
  @Autowired UserAccess userAccess;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void inspectorControlsTheirOwnVisibilityAndDispatchEligibility() throws Exception {
    User inspector = createUser(UserRole.INSPECTOR, UserStatus.ACTIVE);
    User colleague = createUser(UserRole.INSPECTOR, UserStatus.ACTIVE);
    var self = principal(inspector.getId(), UserRole.INSPECTOR);
    assertThat(userAccess.listActiveInspectorPartners())
        .extracting(UserAccess.ActiveUser::id)
        .contains(inspector.getId(), colleague.getId());
    mvc.perform(get(PATH).with(self))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.acceptingNewAssignments").value(true));

    update(self, false);
    update(self, false);
    mvc.perform(get(PATH).with(self))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.acceptingNewAssignments").value(false));
    assertThat(userAccess.listActiveInspectorPartners())
        .extracting(UserAccess.ActiveUser::id)
        .contains(colleague.getId())
        .doesNotContain(inspector.getId());
    assertThat(userAccess.findActiveUser(inspector.getId())).isPresent();
    assertThatThrownBy(() -> userAccess.requireInspectorAcceptingNewAssignments(inspector.getId()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("paused");

    update(self, true);
    update(self, true);
    assertThat(userAccess.listActiveInspectorPartners())
        .extracting(UserAccess.ActiveUser::id)
        .contains(inspector.getId(), colleague.getId());
    userAccess.requireInspectorAcceptingNewAssignments(inspector.getId());
  }

  @Test
  void endpointRejectsManagersInactiveInspectorsAndMissingState() throws Exception {
    User manager = createUser(UserRole.MANAGER, UserStatus.ACTIVE);
    User inspector = createUser(UserRole.INSPECTOR, UserStatus.ACTIVE);
    User inactive = createUser(UserRole.INSPECTOR, UserStatus.SUSPENDED);
    mvc.perform(
            put(PATH)
                .with(principal(manager.getId(), UserRole.MANAGER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"acceptingNewAssignments\":false}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            put(PATH)
                .with(principal(inactive.getId(), UserRole.INSPECTOR))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"acceptingNewAssignments\":false}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            put(PATH)
                .with(principal(inspector.getId(), UserRole.INSPECTOR))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest());
  }

  private void update(RequestPostProcessor actor, boolean accepting) throws Exception {
    mvc.perform(
            put(PATH)
                .with(actor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"acceptingNewAssignments\":" + accepting + "}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.acceptingNewAssignments").value(accepting));
  }

  private User createUser(UserRole role, UserStatus status) {
    var user = new User(UUID.randomUUID() + "@example.test", "Test " + role, null, status);
    user.addRole(role);
    return users.saveAndFlush(user);
  }

  private static RequestPostProcessor principal(UUID id, UserRole role) {
    return jwt()
        .jwt(token -> token.subject(id.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role.name()));
  }
}
