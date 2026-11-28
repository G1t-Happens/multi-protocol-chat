package io.github.g1thappens.chat.api.stream.hrpc;

import com.google.protobuf.InvalidProtocolBufferException;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomRequest;
import io.github.g1thappens.chat.api.rpc.ChatStreamProtoHandler;
import io.github.g1thappens.chat.api.rpc.HrpcErrors;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.BinaryWebSocketHandler;

/**
 * {@code SubscribeToRoom} over hRPC, a server stream: the first binary message of the client is the
 * request, then the feed of the room follows as response frames. As the specification says, the
 * server ignores whatever the client sends after its request.
 */
@Component
final class HrpcSubscribeHandler extends BinaryWebSocketHandler {

  private static final String STREAM = HrpcSubscribeHandler.class.getName() + ".stream";

  private final ChatStreamProtoHandler handler;
  private final HrpcErrors errors;

  HrpcSubscribeHandler(ChatStreamProtoHandler handler, HrpcErrors errors) {
    this.handler = handler;
    this.errors = errors;
  }

  @Override
  protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
    var attributes = session.getAttributes();
    if (attributes.containsKey(STREAM)) {
      return; // the request already arrived
    }
    var stream = new HrpcStream(session, errors);
    attributes.put(STREAM, stream);
    try {
      var request = SubscribeToRoomRequest.parseFrom(message.getPayload());
      // fails before the stream starts
      stream.respond(handler.subscribeToRoom(request, StreamMetrics.Transport.HRPC));
    } catch (InvalidProtocolBufferException malformed) {
      stream.fail(new InvalidInputException("request", "must be a SubscribeToRoomRequest"));
    } catch (RuntimeException failure) {
      stream.fail(failure);
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    if (session.getAttributes().remove(STREAM) instanceof HrpcStream stream) {
      stream.dispose();
    }
  }
}
