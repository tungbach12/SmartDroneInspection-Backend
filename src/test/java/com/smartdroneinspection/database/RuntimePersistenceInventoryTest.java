package com.smartdroneinspection.database;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.TestcontainersConfiguration;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Table;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RuntimePersistenceInventoryTest {

  private static final Set<String> RUNTIME_ENTITY_TABLES =
      Set.of(
          "event_publication",
          "assets",
          "asset_categories",
          "checklist_templates",
          "inspection_items",
          "asset_documents",
          "auth_sessions",
          "drones",
          "drone_document_configs",
          "drone_feature_configs",
          "inspections",
          "inspection_flight_permits",
          "reinspection_defect_verifications",
          "notifications",
          "drone_registration_applications",
          "users",
          "inspector_flight_logs",
          "inspector_reliability_events",
          "field_sessions",
          "field_session_flights",
          "evidence",
          "evidence_upload_sessions",
          "findings",
          "inspection_reports",
          "inspector_ratings",
          "rating_criterion_configs",
          "inspector_profiles",
          "pilot_license_classes",
          "inspector_applications",
          "otp_challenges",
          "service_requests",
          "service_request_deposits",
          "service_request_assets",
          "service_request_messages",
          "service_request_message_attachments",
          "service_request_partner_messages",
          "service_request_partner_message_attachments",
          "service_request_quotes",
          "service_request_quote_items",
          "service_request_occurrences",
          "service_invoices",
          "service_payments",
          "gateway_inbound_transactions",
          "airspace_zones",
          "flight_airspace_violations",
          "inspector_payouts",
          "service_refunds",
          "inspector_receivables",
          "inspector_receivable_recoveries",
          "inspection_finance_settings",
          "platform_operations_settings",
          "platform_media_settings",
          "inspection_messages",
          "inspection_message_attachments",
          "inspection_knowledge_chunks",
          "historical_finding_cases");

  private static final Set<String> TARGET_APPLICATION_TABLES =
      Set.of(
          "users",
          "auth_sessions",
          "drones",
          "drone_document_configs",
          "drone_feature_configs",
          "drone_registration_applications",
          "asset_categories",
          "checklist_templates",
          "inspection_items",
          "assets",
          "asset_documents",
          "inspections",
          "inspection_flight_permits",
          "reinspection_defect_verifications",
          "field_sessions",
          "field_session_flights",
          "evidence",
          "evidence_upload_sessions",
          "findings",
          "inspection_reports",
          "inspector_ratings",
          "rating_criterion_configs",
          "audit_events",
          "notifications",
          "platform_ai_settings",
          "contract_template_versions",
          "service_request_contract_drafts",
          "service_requests",
          "service_request_deposits",
          "service_request_assets",
          "service_request_messages",
          "service_request_message_attachments",
          "service_request_partner_messages",
          "service_request_partner_message_attachments",
          "service_request_quotes",
          "service_request_quote_items",
          "service_request_occurrences",
          "service_invoices",
          "service_payments",
          "gateway_inbound_transactions",
          "airspace_zones",
          "flight_airspace_violations",
          "inspector_payouts",
          "refund_requests",
          "refund_policy_versions",
          "refund_allocations",
          "refund_documents",
          "deposit_refunds",
          "service_refunds",
          "inspector_receivables",
          "inspector_receivable_recoveries",
          "inspection_finance_settings",
          "platform_operations_settings",
          "platform_media_settings",
          "inspection_messages",
          "inspection_message_attachments",
          "inspector_profiles",
          "pilot_license_classes",
          "inspector_applications",
          "otp_challenges",
          "inspector_flight_logs",
          "inspector_reliability_events",
          "inspection_knowledge_chunks",
          "historical_finding_cases");

  @Autowired EntityManagerFactory entityManagerFactory;
  @Autowired JdbcTemplate jdbcTemplate;

  @Test
  void everyRuntimeEntityMapsOnlyToAnEnterpriseSaasTargetTable() {
    Set<String> mappedTables =
        entityManagerFactory.getMetamodel().getEntities().stream()
            .map(entity -> entity.getJavaType().getAnnotation(Table.class))
            .filter(java.util.Objects::nonNull)
            .map(Table::name)
            .collect(Collectors.toSet());

    assertThat(normalized(mappedTables)).containsExactlyInAnyOrderElementsOf(RUNTIME_ENTITY_TABLES);
  }

  @Test
  void applicationTableInventoryContainsOnlyTheTargetTables() {
    Set<String> actualApplicationTables =
        jdbcTemplate
            .queryForList(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = current_schema()
                  AND table_name NOT IN ('event_publication', 'flyway_schema_history')
                """,
                String.class)
            .stream()
            .collect(Collectors.toSet());

    assertThat(TARGET_APPLICATION_TABLES).hasSize(64);
    assertThat(RUNTIME_ENTITY_TABLES).hasSize(56);
    assertThat(actualApplicationTables)
        .containsExactlyInAnyOrderElementsOf(TARGET_APPLICATION_TABLES);
    assertThat(normalized(mappedTableNames()))
        .containsExactlyInAnyOrderElementsOf(RUNTIME_ENTITY_TABLES);
  }

  private Set<String> mappedTableNames() {
    return entityManagerFactory.getMetamodel().getEntities().stream()
        .map(entity -> entity.getJavaType().getAnnotation(Table.class))
        .filter(java.util.Objects::nonNull)
        .map(Table::name)
        .collect(Collectors.toSet());
  }

  private Set<String> normalized(Set<String> values) {
    return values.stream().map(value -> value.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
  }
}
