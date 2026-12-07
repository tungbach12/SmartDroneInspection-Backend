package com.smartdroneinspection.infrastructure.dronehub;

import com.smartdroneinspection.inspections.spi.SmartDroneHubPort;
import com.smartdroneinspection.inspections.spi.TelemetryFrameObserver;
import java.net.http.HttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SmartDroneHubProperties.class)
class SmartDroneHubConfiguration {

  @Bean
  RestClient smartDroneHubRestClient(SmartDroneHubProperties properties) {
    if (properties.baseUrl() == null
        || properties.baseUrl().isBlank()
        || properties.connectTimeout() == null
        || properties.connectTimeout().isNegative()
        || properties.connectTimeout().isZero()
        || properties.readTimeout() == null
        || properties.readTimeout().isNegative()
        || properties.readTimeout().isZero()) {
      throw new IllegalStateException("SmartDroneHub base URL and positive timeouts are required.");
    }
    HttpClient httpClient =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(properties.connectTimeout())
            .build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(properties.readTimeout());
    return RestClient.builder()
        .baseUrl(properties.baseUrl())
        .requestFactory(requestFactory)
        .build();
  }

  @Bean
  TelemetryBridgeTicketStore telemetryBridgeTicketStore() {
    return new TelemetryBridgeTicketStore();
  }

  @Bean
  RemoteTelemetrySessionStore remoteTelemetrySessionStore(
      ObjectMapper objectMapper, ObjectProvider<TelemetryFrameObserver> frameObserverProvider) {
    return new RemoteTelemetrySessionStore(objectMapper, frameObserverProvider);
  }

  @Bean
  TelemetryHandshakeInterceptor telemetryHandshakeInterceptor(
      TelemetryBridgeTicketStore ticketStore, RemoteTelemetrySessionStore sessionStore) {
    return new TelemetryHandshakeInterceptor(ticketStore, sessionStore);
  }

  @Bean
  TelemetryIngestWebSocketHandler telemetryIngestWebSocketHandler(
      ObjectMapper objectMapper, RemoteTelemetrySessionStore sessionStore) {
    return new TelemetryIngestWebSocketHandler(objectMapper, sessionStore);
  }

  @Bean
  SmartDroneHubPort smartDroneHubPort(
      RestClient smartDroneHubRestClient,
      RemoteTelemetrySessionStore remoteStore,
      TelemetryBridgeTicketStore ticketStore) {
    return new RoutingSmartDroneHubPort(
        new SmartDroneHubClient(smartDroneHubRestClient), remoteStore, ticketStore);
  }
}
