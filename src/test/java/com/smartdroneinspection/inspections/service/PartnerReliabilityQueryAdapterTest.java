package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.inspections.domain.InspectorReliabilityEvent.EventType;
import com.smartdroneinspection.inspections.repository.InspectorRatingRepository;
import com.smartdroneinspection.inspections.repository.InspectorReliabilityEventRepository;
import com.smartdroneinspection.inspections.repository.InspectorReliabilityEventRepository.InspectorReliabilityCountProjection;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PartnerReliabilityQueryAdapterTest {

  @Test
  void countsOnlyForceAbortEventsAsNegativeAbortCount() {
    InspectorReliabilityEventRepository events = mock(InspectorReliabilityEventRepository.class);
    InspectorRatingRepository ratings = mock(InspectorRatingRepository.class);
    PartnerReliabilityQueryAdapter adapter = new PartnerReliabilityQueryAdapter(events, ratings);

    UUID inspectorWithWeatherAborts = UUID.randomUUID();
    UUID inspectorWithForceAbort = UUID.randomUUID();
    List<UUID> ids = List.of(inspectorWithWeatherAborts, inspectorWithForceAbort);

    when(events.countByInspectorIds(org.mockito.ArgumentMatchers.anyCollection()))
        .thenReturn(
            List.of(
                projection(inspectorWithWeatherAborts, EventType.ABORT, 3L),
                projection(inspectorWithForceAbort, EventType.ABORT, 2L),
                projection(inspectorWithForceAbort, EventType.FORCE_ABORT, 1L),
                projection(inspectorWithForceAbort, EventType.DECLINE, 1L)));
    when(ratings.summarizeByInspectorIds(org.mockito.ArgumentMatchers.anyCollection()))
        .thenReturn(List.of());

    var result = adapter.countsByInspectorIds(ids);

    assertThat(result.get(inspectorWithWeatherAborts).abortCount()).isZero();
    assertThat(result.get(inspectorWithForceAbort).abortCount()).isEqualTo(1L);
    assertThat(result.get(inspectorWithForceAbort).declineCount()).isEqualTo(1L);
  }

  private static InspectorReliabilityCountProjection projection(
      UUID inspectorId, EventType eventType, long total) {
    return new InspectorReliabilityCountProjection() {
      @Override
      public UUID getInspectorId() {
        return inspectorId;
      }

      @Override
      public EventType getEventType() {
        return eventType;
      }

      @Override
      public long getTotal() {
        return total;
      }
    };
  }
}
