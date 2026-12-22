package com.smartdroneinspection.contracts.service;

import com.smartdroneinspection.contracts.api.dto.response.CollectionResponse.Entry;
import com.smartdroneinspection.contracts.events.PaymentOverdueEvent;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class PaymentCollectionHistory {
  private final JdbcTemplate jdbc;

  PaymentCollectionHistory(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @EventListener
  public void recordEscalation(PaymentOverdueEvent event) {
    if (event.days() != event.restrictionDays()) return;
    jdbc.update(
        """
      INSERT INTO audit_events(action,aggregate_type,aggregate_id,after_status,safe_metadata,created_at)
      SELECT 'MF4_MANUAL_REVIEW','SERVICE_OCCURRENCE',?,'MANUAL_REVIEW','{}'::jsonb,CURRENT_TIMESTAMP
      WHERE NOT EXISTS (SELECT 1 FROM audit_events WHERE action='MF4_MANUAL_REVIEW'
        AND aggregate_type='SERVICE_OCCURRENCE' AND aggregate_id=?)
      """,
        event.occurrenceId(),
        event.occurrenceId());
  }

  static List<Entry> load(JdbcTemplate jdbc, UUID id) {
    return jdbc.query(
        """
      SELECT created_at, action, safe_metadata->>'plan' AS plan, safe_metadata->>'owner' AS owner,
          (safe_metadata->>'nextReview')::date AS review
      FROM audit_events WHERE aggregate_id=? AND aggregate_type='SERVICE_OCCURRENCE'
        AND action IN ('MF4_COLLECTION_PLAN','MF4_MANUAL_REVIEW') ORDER BY created_at DESC
      """,
        (rs, i) ->
            new Entry(
                rs.getTimestamp("created_at").toInstant(),
                rs.getString("plan"),
                rs.getString("owner"),
                rs.getObject("review", LocalDate.class),
                "MF4_MANUAL_REVIEW".equals(rs.getString("action"))),
        id);
  }
}
