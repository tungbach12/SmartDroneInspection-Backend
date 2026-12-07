package com.smartdroneinspection.inspections.spi;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** SPI observer notified when live drone telemetry frames arrive for an inspection session. */
public interface TelemetryFrameObserver {

  void onTelemetryFrame(
      UUID inspectionId,
      UUID fieldSessionId,
      BigDecimal latitude,
      BigDecimal longitude,
      Double altitudeMeters,
      Instant observedAt);

  default void onLiveTelemetry(SmartDroneHubPort.Telemetry telemetry) {
    if (telemetry != null && telemetry.latitude() != null && telemetry.longitude() != null) {
      onTelemetryFrame(
          telemetry.inspectionId(),
          telemetry.fieldSessionId(),
          telemetry.latitude(),
          telemetry.longitude(),
          telemetry.altitudeMeters(),
          telemetry.lastUpdateAt());
    }
  }
}
