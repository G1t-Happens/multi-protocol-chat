package io.github.g1thappens.chat.contract;

import com.google.protobuf.Timestamp;
import io.github.g1thappens.chat.api.proto.v1.ChatRequest;
import io.github.g1thappens.chat.api.proto.v1.ChatResponse;
import io.github.g1thappens.chat.api.proto.v1.JoinRoom;
import io.github.g1thappens.chat.api.proto.v1.Message;
import io.github.g1thappens.chat.api.proto.v1.Room;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.RoomView;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Mono;

/**
 * Reads the messages of {@code chat.proto} into the views that the contracts compare, like a client
 * of the Protobuf-based protocols would, independent of the server's own mapping. gRPC and hRPC
 * carry the same messages, so their clients share this class.
 */
final class ProtoViews {

  private ProtoViews() {}

  static RoomView room(Room room) {
    return new RoomView(
        UUID.fromString(room.getId()),
        room.getName(),
        UUID.fromString(room.getCreatedBy()),
        instant(room.getCreateTime()));
  }

  static MessageView message(Message message) {
    return new MessageView(
        UUID.fromString(message.getId()),
        UUID.fromString(message.getRoomId()),
        message.getSeq(),
        UUID.fromString(message.getAuthorId()),
        message.getText(),
        message.getClientMessageId().isEmpty() ? null : message.getClientMessageId(),
        instant(message.getCreateTime()));
  }

  /** The request with which a client of the {@code Chat} RPC joins a room. */
  static ChatRequest joinRequest(UUID roomId, @Nullable Long afterSeq) {
    var join = JoinRoom.newBuilder().setRoomId(roomId.toString());
    if (afterSeq != null) {
      join.setAfterSeq(afterSeq);
    }
    return ChatRequest.newBuilder().setRequestId("join-1").setJoinRoom(join).build();
  }

  /**
   * A response of the {@code Chat} RPC: messages pass, acks and typing signals are skipped, an
   * error fails.
   */
  static Mono<MessageView> chatMessage(ChatResponse response) {
    return switch (response.getEventCase()) {
      case MESSAGE -> Mono.just(message(response.getMessage()));
      case ERROR -> {
        var error = response.getError();
        yield Mono.error(new ProtocolError(error.getCode(), null, List.of(), error.toString()));
      }
      case ACK, TYPING_CHANGED, EVENT_NOT_SET -> Mono.empty();
    };
  }

  private static Instant instant(Timestamp timestamp) {
    return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
  }
}
