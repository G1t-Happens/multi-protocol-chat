package io.github.g1thappens.chat.api.stream.websocket;

import io.github.g1thappens.chat.api.CorsProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;

/** Registers the WebSocket chat. The security filter chain authenticates its handshake. */
@Configuration(proxyBeanMethods = false)
@EnableWebSocket
class WebSocketConfig {

  /** Browsers send an {@code Origin} header, and origins outside the allowlist are refused. */
  @Bean
  WebSocketConfigurer chatEndpoint(ChatWebSocketHandler handler, CorsProperties cors) {
    return registry ->
        registry
            .addHandler(handler, "/ws/v1/chat")
            .setAllowedOrigins(cors.allowedOrigins().toArray(String[]::new));
  }
}
