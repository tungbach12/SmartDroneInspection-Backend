package com.smartdroneinspection.database;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartdroneinspection.assets.domain.AirspaceZone;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetCategory;
import com.smartdroneinspection.assets.domain.AssetDocument;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.contracts.domain.GatewayInboundTransaction;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequestAsset;
import com.smartdroneinspection.contracts.domain.ServiceRequestDeposit;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuoteItem;
import com.smartdroneinspection.inspections.domain.Evidence;
import com.smartdroneinspection.inspections.domain.EvidenceUploadSession;
import com.smartdroneinspection.inspections.domain.FieldSession;
import com.smartdroneinspection.inspections.domain.FieldSessionFlight;
import com.smartdroneinspection.inspections.domain.Finding;
import com.smartdroneinspection.inspections.domain.FlightAirspaceViolation;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.domain.InspectionFlightPermit;
import com.smartdroneinspection.inspections.domain.InspectionReport;
import com.smartdroneinspection.inspections.domain.InspectorRating;
import com.smartdroneinspection.inspections.domain.InspectorReliabilityEvent;
import com.smartdroneinspection.inspections.domain.PlatformMediaSettings;
import com.smartdroneinspection.inspections.domain.RatingCriterionConfig;
import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.users.domain.AuthSession;
import com.smartdroneinspection.users.domain.InspectorProfile;
import com.smartdroneinspection.users.domain.OtpChallenge;
import com.smartdroneinspection.users.domain.User;
import java.util.List;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.dialect.PostgreSQLDialect;
import org.junit.jupiter.api.Test;

class PersistenceEntityMappingTest {

  private static final List<Class<?>> FEATURE_ENTITIES =
      List.of(
          AirspaceZone.class,
          Asset.class,
          AssetCategory.class,
          AssetDocument.class,
          Drone.class,
          GatewayInboundTransaction.class,
          ServiceRequest.class,
          ServiceRequestAsset.class,
          ServiceRequestDeposit.class,
          ServiceRequestQuoteItem.class,
          FlightAirspaceViolation.class,
          Inspection.class,
          InspectionFlightPermit.class,
          InspectorReliabilityEvent.class,
          FieldSession.class,
          FieldSessionFlight.class,
          InspectorRating.class,
          RatingCriterionConfig.class,
          Evidence.class,
          EvidenceUploadSession.class,
          Finding.class,
          InspectionReport.class,
          PlatformMediaSettings.class,
          Notification.class,
          AuthSession.class,
          InspectorProfile.class,
          OtpChallenge.class,
          User.class);

  @Test
  void allFeatureEntitiesBuildValidHibernateMetadataWithoutDatabaseAccess() {
    StandardServiceRegistry registry =
        new StandardServiceRegistryBuilder()
            .applySetting("hibernate.dialect", PostgreSQLDialect.class.getName())
            .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
            .build();
    try {
      MetadataSources sources = new MetadataSources(registry);
      FEATURE_ENTITIES.forEach(sources::addAnnotatedClass);
      Metadata metadata = sources.buildMetadata();

      assertThat(metadata.getEntityBindings()).hasSize(FEATURE_ENTITIES.size());
      assertThat(metadata.getEntityBindings())
          .allSatisfy(binding -> assertThat(binding.getTable()).isNotNull());
    } finally {
      StandardServiceRegistryBuilder.destroy(registry);
    }
  }
}
