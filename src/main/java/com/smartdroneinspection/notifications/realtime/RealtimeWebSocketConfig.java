package com.smartdroneinspection.notifications.realtime;

import com.smartdroneinspection.shared.config.AuthProperties;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** Registers the authenticated native WebSocket endpoint for inspection settlement updates. */
@Configuration
@EnableWebSocket
public class RealtimeWebSocketConfig implements WebSocketConfigurer {

  private final InspectionRealtimeWebSocketHandler handler;
  private final RealtimeTicketHandshakeInterceptor handshakeInterceptor;
  private final AuthProperties authProperties;

  public RealtimeWebSocketConfig(
      InspectionRealtimeWebSocketHandler handler,
      RealtimeTicketHandshakeInterceptor handshakeInterceptor,
      AuthProperties authProperties) {
    this.handler = handler;
    this.handshakeInterceptor = handshakeInterceptor;
    this.authProperties = authProperties;
  }

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    List<String> patterns = new ArrayList<>();
    if (authProperties.getAllowedOrigins() != null) {
      patterns.addAll(authProperties.getAllowedOrigins());
    }
    patterns.add("http://localhost:[*]");
    patterns.add("http://127.0.0.1:[*]");
    patterns.add("https://*.duckdns.org");

    registry
        .addHandler(handler, "/api/v1/ws/inspections")
        .addInterceptors(handshakeInterceptor)
        .setAllowedOriginPatterns(patterns.toArray(String[]::new));
  }
}
