package io.github.g1thappens.chat.api.stream;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/** Limits of the container's WebSocket implementation, for all WebSocket paths. */
@Configuration(proxyBeanMethods = false)
class WebSocketContainerConfig {

  /**
   * The container closes a session with 1009 if a message is too large, before any handler sees it.
   * Text messages are chat frames, binary ones the requests of hRPC streams. There is no idle
   * timeout here: the container counts the server's own pings as activity, so the chat detects
   * silent clients itself.
   */
  @Bean
  ServletServerContainerFactoryBean webSocketContainer(TransportProperties properties) {
    var limits = properties.websocket();
    var container = new ServletServerContainerFactoryBean();
    container.setMaxTextMessageBufferSize(Math.toIntExact(limits.maxTextMessage().toBytes()));
    container.setMaxBinaryMessageBufferSize(Math.toIntExact(limits.maxBinaryMessage().toBytes()));
    return container;
  }
}
