package io.github.g1thappens.chat.api.stream.hrpc;

import com.google.protobuf.MessageLite;
import io.github.g1thappens.chat.api.rpc.HrpcErrors;
import java.io.IOException;
import java.nio.ByteBuffer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;

/**
 * The server side of one streaming RPC on its WebSocket connection, framed as the specification
 * says: every frame is binary and starts with an opcode, {@code 0} before a response and {@code 1}
 * before an {@code hrpc.v1.Error}. An error is the last frame of a stream, the connection closes
 * after it.
 *
 * <p>A stream has one writer at a time, as a WebSocket session requires: responses, their failure
 * and their completion come through one subscription, and an error for the request itself is sent
 * before that subscription exists. A send blocks while the client doesn't read. The messages of its
 * rooms then wait in the bounded buffers of their subscriptions, the replies of a chat in the
 * session's reply buffer; an overflow ends the stream with {@code resource_exhausted}.
 */
final class HrpcStream {

  private static final Logger log = LoggerFactory.getLogger(HrpcStream.class);
  private static final byte MESSAGE = 0;
  private static final byte ERROR = 1;

  private final WebSocketSession session;
  private final HrpcErrors errors;
  private final @Nullable String requestId;
  private final Disposable.Swap responses = Disposables.swap();

  HrpcStream(WebSocketSession session, HrpcErrors errors) {
    this.session = session;
    this.errors = errors;
    this.requestId = HrpcHandshakeInterceptor.requestId(session);
  }

  /**
   * Writes the responses to the client. When they complete, which happens on shutdown, the
   * connection closes with 1001 and clients reconnect to resume.
   */
  void respond(Flux<? extends MessageLite> responses) {
    this.responses.update(
        responses.subscribe(
            response -> send(MESSAGE, response), this::fail, () -> close(CloseStatus.GOING_AWAY)));
  }

  /** Ends the stream with the error for a failure. */
  void fail(Throwable failure) {
    send(ERROR, errors.of(failure, requestId));
    close(CloseStatus.NORMAL);
  }

  /** Ends the responses, and with them their room subscriptions, once the connection is closed. */
  void dispose() {
    responses.dispose();
  }

  /**
   * Sends a frame and ends the connection if that fails. It never throws: a failed send means the
   * connection is over, not that the stream failed, and that happens all the time when a client
   * closes while responses are on their way.
   */
  private void send(byte opcode, MessageLite message) {
    if (!session.isOpen()) {
      return; // closed in the meantime, the handler disposes the stream
    }
    var frame = ByteBuffer.allocate(1 + message.getSerializedSize());
    frame.put(opcode).put(message.toByteArray()).flip();
    try {
      session.sendMessage(new BinaryMessage(frame));
    } catch (IOException | IllegalStateException gone) {
      close(CloseStatus.SERVER_ERROR); // broken, timed out, or closed right now
    }
  }

  private void close(CloseStatus status) {
    try {
      session.close(status);
    } catch (IOException failure) {
      log.debug("Closing a broken WebSocket failed", failure);
    }
  }
}
