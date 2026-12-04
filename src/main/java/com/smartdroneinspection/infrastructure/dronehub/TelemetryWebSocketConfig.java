package com.smartdroneinspection.infrastructure.dronehub;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** Registers the ticket-authenticated WebSocket endpoint for companion bridge telemetry push. */
@Configuration
@EnableWebSocket
class TelemetryWebSocketConfig implements WebSocketConfigurer {

  private final TelemetryIngestWebSocketHandler handler;
  private final TelemetryHandshakeInterceptor handshakeInterceptor;

  TelemetryWebSocketConfig(
      TelemetryIngestWebSocketHandler handler, TelemetryHandshakeInterceptor handshakeInterceptor) {
    this.handler = handler;
    this.handshakeInterceptor = handshakeInterceptor;
  }

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    registry
        .addHandler(handler, "/api/v1/ws/telemetry")
        .addInterceptors(handshakeInterceptor)
        .setAllowedOriginPatterns("*");
  }
}
