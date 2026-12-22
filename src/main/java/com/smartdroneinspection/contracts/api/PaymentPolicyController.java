package com.smartdroneinspection.contracts.api;

import com.smartdroneinspection.contracts.service.PaymentPolicy;
import com.smartdroneinspection.contracts.service.PaymentPolicyService;
import com.smartdroneinspection.shared.api.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/contracts/admin/finance-settings/payment-policy")
@PreAuthorize("hasRole('ADMIN')")
public class PaymentPolicyController {
  private final PaymentPolicyService policies;

  public PaymentPolicyController(PaymentPolicyService policies) {
    this.policies = policies;
  }

  @GetMapping
  public ApiResponse<PaymentPolicyService.Settings> get(@AuthenticationPrincipal Jwt jwt) {
    return ApiResponse.success(policies.settings(UUID.fromString(jwt.getSubject())));
  }

  @PutMapping
  public ApiResponse<PaymentPolicyService.Settings> update(
      @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody PaymentPolicy policy,
      @RequestParam(required = false) UUID revision) {
    return ApiResponse.success(policies.save(UUID.fromString(jwt.getSubject()), policy, revision));
  }
}
