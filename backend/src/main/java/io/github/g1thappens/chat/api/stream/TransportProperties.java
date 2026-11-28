package io.github.g1thappens.chat.api.stream;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Settings of the streaming transports.
 *
 * @param sseHeartbeat interval of the SSE comment that keeps proxies from closing a quiet stream;
 *     writing it is also what detects a client that is gone
 * @param sseRetry reconnect delay that SSE clients are told
 * @param maxRoomsPerSession max rooms one bidirectional session can join
 * @param replyBuffer max acks and errors buffered for a bidirectional session whose client doesn't
 *     read them; a client that falls further behind loses its session
 * @param websocket settings of the WebSocket connections
 */
@ConfigurationProperties("chat.transport")
public record TransportProperties(
    @DefaultValue("20s") Duration sseHeartbeat,
    @DefaultValue("3s") Duration sseRetry,
    @DefaultValue("50") int maxRoomsPerSession,
    @DefaultValue("256") int replyBuffer,
    @DefaultValue WebSocket websocket) {

  public TransportProperties {
    if (!sseHeartbeat.isPositive()
        || !sseRetry.isPositive()
        || maxRoomsPerSession < 1
        || replyBuffer < 1) {
      throw new IllegalArgumentException(
          "chat.transport.sse-heartbeat, sse-retry, max-rooms-per-session and reply-buffer must be"
              + " positive");
    }
  }

  /**
   * Settings of the WebSocket connections. The message limits apply to every WebSocket path, the
   * rest only to the WebSocket chat.
   *
   * @param maxTextMessage largest accepted text message, i.e. a frame of the WebSocket chat; a
   *     larger one closes the session with 1009
   * @param maxBinaryMessage largest accepted binary message, i.e. a request of an hRPC stream; a
   *     larger one closes the session with 1009
   * @param sendBuffer max bytes buffered for a client that receives slower than it is sent to
   * @param sendTimeLimit max time a single send may take
   * @param pingInterval interval of the server's pings, which clients answer with pongs
   * @param idleTimeout time without any frame from the client, pongs included, after which the
   *     session is closed; has to be longer than the ping interval
   */
  public record WebSocket(
      @DefaultValue("16KB") DataSize maxTextMessage,
      @DefaultValue("64KB") DataSize maxBinaryMessage,
      @DefaultValue("512KB") DataSize sendBuffer,
      @DefaultValue("10s") Duration sendTimeLimit,
      @DefaultValue("25s") Duration pingInterval,
      @DefaultValue("60s") Duration idleTimeout) {

    public WebSocket {
      if (!pingInterval.isPositive() || pingInterval.compareTo(idleTimeout) >= 0) {
        throw new IllegalArgumentException(
            "chat.transport.websocket.ping-interval must be positive and below idle-timeout");
      }
    }
  }
}
