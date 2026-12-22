package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PaymentPolicyService {
  private static final JsonMapper JSON = JsonMapper.shared();
  private final JdbcTemplate jdbc;
  private final UserAccess users;

  public PaymentPolicyService(JdbcTemplate jdbc, UserAccess users) {
    this.jdbc = jdbc;
    this.users = users;
  }

  public record Revision(UUID id, UUID actor, Instant changedAt, PaymentPolicy policy) {}

  public record Settings(PaymentPolicy current, PaymentPolicy defaults, List<Revision> history) {}

  private void requireAdmin(UUID id) {
    if (users.findActiveUser(id).filter(user -> user.hasRole(Roles.ADMIN)).isEmpty())
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Admin access required");
  }

  // Each change appends a complete snapshot, following the existing MF4 refund window ledger.
  private List<Revision> revisions(int limit) {
    return jdbc.query(
        """
        SELECT id,actor_user_id,created_at,safe_metadata::text AS policy FROM audit_events
        WHERE action='MF4_PAYMENT_POLICY' AND aggregate_type='PAYMENT_POLICY'
        ORDER BY created_at DESC, id DESC LIMIT ?
        """,
        (rs, i) ->
            new Revision(
                rs.getObject("id", UUID.class),
                rs.getObject("actor_user_id", UUID.class),
                rs.getTimestamp("created_at").toInstant(),
                JSON.readValue(rs.getString("policy"), PaymentPolicy.class)),
        limit);
  }

  public PaymentPolicy current() {
    return jdbc.queryForObject(
        """
      SELECT jsonb_build_object('advanceDays',advance_days,'planDays',plan_days,'restrictionDays',restriction_days,
        'reminders',coalesce((SELECT jsonb_agg(jsonb_build_object('offset',day_offset,'roles',roles,'enabled',enabled)
        ORDER BY day_offset) FROM payment_reminder_rules),'[]'::jsonb))::text FROM payment_policies WHERE singleton
      """,
        (rs, i) -> JSON.readValue(rs.getString(1), PaymentPolicy.class));
  }

  @Transactional(readOnly = true)
  public Settings settings(UUID id) {
    requireAdmin(id);
    return snapshot();
  }

  private Settings snapshot() {
    var history = revisions(50);
    var defaults = PaymentPolicy.defaults();
    return new Settings(current(), defaults, history);
  }

  @Transactional
  public Settings save(UUID id, PaymentPolicy policy, UUID expectedRevision) {
    requireAdmin(id);
    policy.validateRules();
    jdbc.execute("SELECT pg_advisory_xact_lock(400401)");
    var latest =
        jdbc.queryForObject(
            "SELECT revision FROM payment_policies WHERE singleton FOR UPDATE", UUID.class);
    if (!java.util.Objects.equals(expectedRevision, latest))
      throw new BusinessException(
          HttpStatus.CONFLICT, "PAYMENT_POLICY_CHANGED", "Settings changed. Reload before saving.");
    UUID revision = UUID.randomUUID();
    jdbc.update(
        "UPDATE payment_policies SET advance_days=?,plan_days=?,restriction_days=?,revision=? WHERE singleton",
        policy.advanceDays(),
        policy.planDays(),
        policy.restrictionDays(),
        revision);
    jdbc.update("DELETE FROM payment_reminder_rules");
    for (var r : policy.reminders())
      jdbc.update(
          "INSERT INTO payment_reminder_rules(day_offset,enabled,roles) VALUES (?,?,?::jsonb)",
          r.offset(),
          r.enabled(),
          JSON.writeValueAsString(r.roles()));
    jdbc.update(
        """
        INSERT INTO audit_events(id,actor_user_id,action,aggregate_type,aggregate_id,after_status,safe_metadata,created_at)
        VALUES (?,?,'MF4_PAYMENT_POLICY','PAYMENT_POLICY',?,'UPDATED',?::jsonb,clock_timestamp())
        """,
        revision,
        id,
        new UUID(0, 0),
        JSON.writeValueAsString(policy));
    return snapshot();
  }
}
