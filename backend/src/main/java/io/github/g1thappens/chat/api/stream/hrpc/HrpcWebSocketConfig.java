package io.github.g1thappens.chat.api.stream.hrpc;

import io.github.g1thappens.chat.api.CorsProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.ServletWebSocketHandlerRegistry;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * Registers the hRPC streaming RPCs as WebSocket endpoints on the paths that gRPC uses. The
 * security filter chain authenticates their handshakes.
 */
@Configuration(proxyBeanMethods = false)
class HrpcWebSocketConfig {

  /**
   * The handshake selects the subprotocol {@code hrpc1}, which the specification requires in the
   * answer. Browsers send an {@code Origin} header, and origins outside the allowlist are refused.
   */
  @Bean
  WebSocketConfigurer hrpcStreams(
      HrpcSubscribeHandler subscribeToRoom,
      HrpcChatHandler chat,
      HrpcHandshakeInterceptor interceptor,
      CorsProperties cors) {
    var handshake = new DefaultHandshakeHandler();
    handshake.setSupportedProtocols(HrpcHandshakeInterceptor.SUBPROTOCOL);
    return registry -> {
      registry
          .addHandler(subscribeToRoom, "/chat.v1.ChatStreamService/SubscribeToRoom")
          .addHandler(chat, "/chat.v1.ChatStreamService/Chat")
          .setHandshakeHandler(handshake)
          .addInterceptors(interceptor)
          .setAllowedOrigins(cors.allowedOrigins().toArray(String[]::new));
      // Spring MVC asks the controllers first by default, and the hRPC controller answers every
      // path below /chat.v1. that it doesn't serve itself as an unknown RPC
      ((ServletWebSocketHandlerRegistry) registry).setOrder(-1);
    };
  }
}
