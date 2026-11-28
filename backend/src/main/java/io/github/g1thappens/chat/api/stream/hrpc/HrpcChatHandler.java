package io.github.g1thappens.chat.api.stream.hrpc;

import com.google.protobuf.InvalidProtocolBufferException;
import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.proto.v1.ChatRequest;
import io.github.g1thappens.chat.api.rpc.ChatStreamProtoHandler;
import io.github.g1thappens.chat.api.rpc.HrpcErrors;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.BinaryWebSocketHandler;

/**
 * {@code Chat} over hRPC, a bidirectional stream: every binary message of the client is a {@code
 * ChatRequest}, every response frame a {@code ChatResponse}. The chat ends when the client closes
 * the connection.
 *
 * <p>Like in gRPC, a failed request gets a response with the error and the chat goes on; an error
 * frame only ends the stream for what ends the whole chat.
 */
@Component
final class HrpcChatHandler extends BinaryWebSocketHandler {

  private static final String CONNECTION = HrpcChatHandler.class.getName() + ".connection";

  private final ChatStreamProtoHandler handler;
  private final HrpcErrors errors;

  HrpcChatHandler(ChatStreamProtoHandler handler, HrpcErrors errors) {
    this.handler = handler;
    this.errors = errors;
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    var principal = Objects.requireNonNull(session.getPrincipal(), "the handshake is secured");
    var chat = handler.chat(CurrentUser.id(principal), StreamMetrics.Transport.HRPC);
    var stream = new HrpcStream(session, errors);
    session.getAttributes().put(CONNECTION, new Connection(stream, chat));
    stream.respond(chat.responses());
  }

  @Override
  protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
    if (!(session.getAttributes().get(CONNECTION) instanceof Connection connection)) {
      return; // closed in the meantime
    }
    try {
      connection.chat().handle(ChatRequest.parseFrom(message.getPayload()));
    } catch (InvalidProtocolBufferException malformed) {
      connection.chat().reject(new InvalidInputException("request", "must be a ChatRequest"));
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    if (session.getAttributes().remove(CONNECTION) instanceof Connection connection) {
      connection.stream().dispose();
    }
  }

  /** One open connection: its stream of responses and the chat behind them. */
  private record Connection(HrpcStream stream, ChatStreamProtoHandler.Chat chat) {}
}
