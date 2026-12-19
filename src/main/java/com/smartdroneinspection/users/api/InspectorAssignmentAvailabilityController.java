package com.smartdroneinspection.users.api;

import com.smartdroneinspection.shared.api.ApiResponse;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.users.service.UserAccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me/assignment-availability")
@PreAuthorize("hasRole('" + Roles.INSPECTOR + "')")
public class InspectorAssignmentAvailabilityController {
  private final UserAccessService users;

  public InspectorAssignmentAvailabilityController(UserAccessService users) {
    this.users = users;
  }

  @GetMapping
  public ApiResponse<AssignmentAvailability> get(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(
        new AssignmentAvailability(
            users.getOwnAssignmentAvailability(UUID.fromString(jwt.getSubject()))));
  }

  @PutMapping
  public ApiResponse<AssignmentAvailability> update(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateAvailability input) {
    return ApiResponse.success(
        new AssignmentAvailability(
            users.setOwnAssignmentAvailability(
                UUID.fromString(jwt.getSubject()), input.acceptingNewAssignments())));
  }

  public record AssignmentAvailability(boolean acceptingNewAssignments) {}

  public record UpdateAvailability(@NotNull Boolean acceptingNewAssignments) {}
}
