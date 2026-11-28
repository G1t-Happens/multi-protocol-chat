package io.github.g1thappens.chat.api.rpc;

import io.github.g1thappens.chat.api.Ids;
import io.github.g1thappens.chat.api.proto.v1.Ack;
import io.github.g1thappens.chat.api.proto.v1.ChatError;
import io.github.g1thappens.chat.api.proto.v1.ChatRequest;
import io.github.g1thappens.chat.api.proto.v1.ChatResponse;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomResponse;
import io.github.g1thappens.chat.api.proto.v1.TypingChanged;
import io.github.g1thappens.chat.api.stream.ChatCommand;
import io.github.g1thappens.chat.api.stream.ChatEvent;
import io.github.g1thappens.chat.api.stream.ChatSession;
import io.github.g1thappens.chat.api.stream.ChatSessions;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.github.g1thappens.chat.service.RoomBroadcaster;
import io.github.g1thappens.chat.service.model.ChatException;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.PostMessage;
import java.util.UUID;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * The streams of {@code chat.v1.ChatStreamService}, regardless of the transport: each takes request
 * messages and produces response messages. gRPC writes them to a call, hRPC to a WebSocket.
 */
@Component
public final class ChatStreamProtoHandler {

  private final RoomBroadcaster broadcaster;
  private final ChatSessions sessions;
  private final StreamMetrics metrics;

  public ChatStreamProtoHandler(
      RoomBroadcaster broadcaster, ChatSessions sessions, StreamMetrics metrics) {
    this.broadcaster = broadcaster;
    this.sessions = sessions;
    this.metrics = metrics;
  }

  /**
   * The feed of a room. It completes on shutdown and fails for a client that reads too slowly.
   *
   * @param transport the transport the subscription counts for
   * @throws ChatException right away, before the stream starts, if the request is invalid or the
   *     room doesn't exist
   */
  public Flux<SubscribeToRoomResponse> subscribeToRoom(
      SubscribeToRoomRequest request, StreamMetrics.Transport transport) {
    var roomId = Ids.parse("roomId", request.getRoomId());
    var afterSeq = request.hasAfterSeq() ? request.getAfterSeq() : null;
    return metrics
        .track(broadcaster.messages(roomId, afterSeq), transport)
        .map(message ->
            SubscribeToRoomResponse.newBuilder().setMessage(ProtoMapper.message(message)).build());
  }

  /**
   * Opens a chat for the user.
   *
   * @param transport the transport the joined rooms count for
   */
  public Chat chat(UUID userId, StreamMetrics.Transport transport) {
    return new Chat(sessions.open(userId, transport));
  }

  /**
   * One {@code Chat} call: a {@link ChatSession} that speaks the messages of {@code chat.proto}.
   * The transport subscribes to {@link #responses()} once and hands in the requests one at a time;
   * cancelling the subscription ends the chat.
   */
  public static final class Chat {

    private final ChatSession session;

    private Chat(ChatSession session) {
      this.session = session;
    }

    /** The responses for the client. Subscribe once, before the first request. */
    public Flux<ChatResponse> responses() {
      return session.events().map(Chat::response);
    }

    /** Handles a request. A failed one gets an error and the chat goes on. */
    public void handle(ChatRequest request) {
      ChatCommand command;
      try {
        command = command(request);
      } catch (InvalidInputException invalid) {
        session.reject(ProtoMapper.nullIfEmpty(request.getRequestId()), invalid);
        return;
      }
      session.handle(command);
    }

    /** Answers input that the transport couldn't read as a request at all. */
    public void reject(InvalidInputException invalid) {
      session.reject(null, invalid);
    }

    /** Checks the required fields; {@link PostMessage} checks the content of a message. */
    private static ChatCommand command(ChatRequest request) {
      var requestId = ProtoMapper.nullIfEmpty(request.getRequestId());
      return switch (request.getEventCase()) {
        case JOIN_ROOM -> {
          var join = request.getJoinRoom();
          var afterSeq = join.hasAfterSeq() ? join.getAfterSeq() : null;
          yield new ChatCommand.Join(requestId, Ids.parse("roomId", join.getRoomId()), afterSeq);
        }
        case LEAVE_ROOM -> {
          var leave = request.getLeaveRoom();
          yield new ChatCommand.Leave(requestId, Ids.parse("roomId", leave.getRoomId()));
        }
        case SEND_MESSAGE -> {
          var send = request.getSendMessage();
          var message =
              new PostMessage(
                  Ids.parse("roomId", send.getRoomId()),
                  send.getText(),
                  ProtoMapper.nullIfEmpty(send.getClientMessageId()));
          yield new ChatCommand.Send(requestId, message);
        }
        case SET_TYPING -> {
          var typing = request.getSetTyping();
          yield new ChatCommand.SetTyping(
              requestId, Ids.parse("roomId", typing.getRoomId()), typing.getTyping());
        }
        case EVENT_NOT_SET ->
            throw new InvalidInputException(
                "event", "must be join_room, leave_room, send_message or set_typing");
      };
    }

    private static ChatResponse response(ChatEvent event) {
      var response = ChatResponse.newBuilder();
      switch (event) {
        case ChatEvent.Ack ack -> response.setAck(ack(ack));
        case ChatEvent.Failure failure ->
            response.setError(
                ChatError.newBuilder()
                    .setRequestId(ProtoMapper.emptyIfNull(failure.requestId()))
                    .setCode(failure.code().value())
                    .setMessage(
                        failure.violations().isEmpty()
                            ? failure.message()
                            : ProtoMapper.describe(failure.violations())));
        case ChatEvent.MessageAdded added ->
            response.setMessage(ProtoMapper.message(added.message()));
        case ChatEvent.TypingChanged typing ->
            response.setTypingChanged(
                TypingChanged.newBuilder()
                    .setRoomId(typing.roomId().toString())
                    .setUserId(typing.userId().toString())
                    .setTyping(typing.typing()));
      }
      return response.build();
    }

    private static Ack ack(ChatEvent.Ack ack) {
      var response = Ack.newBuilder().setRequestId(ProtoMapper.emptyIfNull(ack.requestId()));
      var messageId = ack.messageId();
      var seq = ack.seq();
      if (messageId != null && seq != null) { // both or neither, only a sent message has them
        response.setMessageId(messageId.toString()).setSeq(seq);
      }
      return response.build();
    }
  }
}
