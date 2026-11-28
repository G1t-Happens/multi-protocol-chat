package io.github.g1thappens.chat.api.stream.websocket;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.stream.ChatEvent;
import io.github.g1thappens.chat.api.stream.ChatSession;
import io.github.g1thappens.chat.api.stream.ChatSessions;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.github.g1thappens.chat.api.stream.TransportProperties;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.task.SimpleAsyncTaskSchedulerBuilder;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.SessionLimitExceededException;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import reactor.core.Disposable;
import reactor.core.Disposables;

/**
 * The WebSocket chat on {@code /ws/v1/chat}: one {@link ChatSession} per connection, JSON text
 * frames in both directions.
 *
 * <p>Events and pings come from different threads. A {@link ConcurrentWebSocketSessionDecorator}
 * lets one of them send at a time and buffers the others. A client that can't keep up exceeds its
 * buffer, its send time limit, its room subscriptions or its session's reply buffer and is closed
 * with 1008. Pings keep proxies from closing quiet connections, and a client that sends nothing,
 * not even pongs, for the idle timeout is closed with 1001. Unexpected errors close with 1011.
 *
 * <p>The handler owns the scheduler for its pings. As a bean, the scheduler would count as the
 * application's {@code Executor}, and Boot would no longer provide the task executor that Spring
 * MVC uses to write server-sent events.
 */
@Component
final class ChatWebSocketHandler extends TextWebSocketHandler implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(ChatWebSocketHandler.class);
  private static final String CONNECTION = ChatWebSocketHandler.class.getName() + ".connection";
  private static final CloseStatus TOO_SLOW =
      CloseStatus.POLICY_VIOLATION.withReason("Client too slow");
  private static final CloseStatus IDLE = CloseStatus.GOING_AWAY.withReason("Idle timeout");

  private final ChatSessions sessions;
  private final Frames frames;
  private final SimpleAsyncTaskScheduler heartbeats; // a thread per ping, so none waits for another
  private final Clock clock;
  private final int sendTimeLimitMillis;
  private final int sendBufferBytes;
  private final Duration pingInterval;
  private final Duration idleTimeout;

  ChatWebSocketHandler(
      ChatSessions sessions,
      Frames frames,
      SimpleAsyncTaskSchedulerBuilder schedulers,
      Clock clock,
      TransportProperties properties) {
    this.sessions = sessions;
    this.frames = frames;
    this.heartbeats = schedulers.threadNamePrefix("websocket-heartbeat-").build();
    this.clock = clock;
    var websocket = properties.websocket();
    this.sendTimeLimitMillis = Math.toIntExact(websocket.sendTimeLimit().toMillis());
    this.sendBufferBytes = Math.toIntExact(websocket.sendBuffer().toBytes());
    this.pingInterval = websocket.pingInterval();
    this.idleTimeout = websocket.idleTimeout();
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    var principal = Objects.requireNonNull(session.getPrincipal(), "the handshake is secured");
    var chat = sessions.open(CurrentUser.id(principal), StreamMetrics.Transport.WEBSOCKET);
    var connection = new Connection(session, chat);
    session.getAttributes().put(CONNECTION, connection);
    connection.open();
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    var connection = connectionOf(session);
    if (connection != null) {
      connection.received();
      frames.dispatch(message.getPayload(), connection.chat);
    }
  }

  @Override
  protected void handlePongMessage(WebSocketSession session, PongMessage message) {
    var connection = connectionOf(session);
    if (connection != null) {
      connection.received();
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    if (session.getAttributes().remove(CONNECTION) instanceof Connection connection) {
      connection.close();
    }
  }

  @Override
  public void destroy() {
    heartbeats.close();
  }

  /** {@code null} only after the connection is closed. */
  private static @Nullable Connection connectionOf(WebSocketSession session) {
    return (Connection) session.getAttributes().get(CONNECTION);
  }

  /** One open connection: its session, its chat and its heartbeat. */
  private final class Connection {

    private final WebSocketSession session;
    private final WebSocketSession sender; // one sender at a time, the others get buffered
    private final ChatSession chat;
    private final Disposable.Composite resources = Disposables.composite();
    private volatile Instant lastReceived;

    Connection(WebSocketSession session, ChatSession chat) {
      this.session = session;
      this.sender =
          new ConcurrentWebSocketSessionDecorator(session, sendTimeLimitMillis, sendBufferBytes);
      this.chat = chat;
      this.lastReceived = clock.instant();
    }

    void open() {
      resources.add(chat.events().subscribe(this::send, this::fail, this::serverStopping));
      var heartbeat =
          heartbeats.scheduleAtFixedRate(
              this::heartbeat, clock.instant().plus(pingInterval), pingInterval);
      resources.add(() -> heartbeat.cancel(false));
    }

    void received() {
      lastReceived = clock.instant();
    }

    /** Ends the chat session and the heartbeat. */
    void close() {
      resources.dispose();
    }

    private void send(ChatEvent event) {
      send(new TextMessage(frames.encode(event)));
    }

    /**
     * Sends a frame and ends the connection if that fails. It never throws: a failed send means the
     * connection is over, not that the chat session failed, and that happens all the time when a
     * client closes while events are on their way.
     */
    private void send(WebSocketMessage<?> message) {
      if (!session.isOpen()) {
        return; // closed in the meantime, afterConnectionClosed ends the chat session
      }
      try {
        sender.sendMessage(message);
      } catch (SessionLimitExceededException tooSlow) {
        disconnect(TOO_SLOW);
      } catch (IOException | IllegalStateException gone) {
        disconnect(CloseStatus.SERVER_ERROR); // broken, or closed right now
      }
    }

    /** The chat session ended for a reason of its own. */
    private void fail(Throwable error) {
      if (error instanceof SubscriberOverflowException) {
        disconnect(TOO_SLOW);
        return;
      }
      log.error("Chat session failed", error);
      disconnect(CloseStatus.SERVER_ERROR);
    }

    private void serverStopping() {
      disconnect(CloseStatus.GOING_AWAY);
    }

    private void heartbeat() {
      if (Duration.between(lastReceived, clock.instant()).compareTo(idleTimeout) > 0) {
        disconnect(IDLE);
      } else {
        send(new PingMessage());
      }
    }

    /**
     * Closes the session directly, since the decorator would turn any status into 4500 after a
     * limit.
     */
    private void disconnect(CloseStatus status) {
      try {
        session.close(status);
      } catch (IOException failure) {
        log.debug("Closing a broken WebSocket failed", failure);
      }
    }
  }
}
