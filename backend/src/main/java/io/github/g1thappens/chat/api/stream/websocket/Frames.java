package io.github.g1thappens.chat.api.stream.websocket;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.g1thappens.chat.api.MessageResponse;
import io.github.g1thappens.chat.api.stream.ChatCommand;
import io.github.g1thappens.chat.api.stream.ChatEvent;
import io.github.g1thappens.chat.api.stream.ChatSession;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.PostMessage;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON text frames of the WebSocket chat in both directions, as documented in {@code
 * docs/asyncapi.yaml}: {@code {"type": …, "requestId": …, "payload": {…}}}.
 */
@Component
final class Frames {

  private final JsonMapper json;

  Frames(JsonMapper json) {
    this.json = json;
  }

  /** Parses a client frame and passes it to the session, which also answers unusable frames. */
  void dispatch(String frame, ChatSession session) {
    var inbound = parse(frame);
    if (inbound == null) {
      var detail = "must be a JSON object {type, requestId, payload}";
      session.reject(null, new InvalidInputException("frame", detail));
      return;
    }
    ChatCommand command;
    try {
      command = command(inbound);
    } catch (InvalidInputException invalid) {
      session.reject(inbound.requestId(), invalid);
      return;
    }
    session.handle(command);
  }

  /** Turns an event into a server frame. */
  String encode(ChatEvent event) {
    var frame =
        switch (event) {
          case ChatEvent.Ack ack ->
              new Outbound("ack", ack.requestId(), new AckPayload(ack.messageId(), ack.seq()));
          case ChatEvent.Failure failure ->
              new Outbound(
                  "error",
                  failure.requestId(),
                  new ErrorPayload(
                      failure.code().value(),
                      failure.message(),
                      failure.violations().isEmpty() ? null : failure.violations()));
          case ChatEvent.MessageAdded added ->
              new Outbound("message.new", null, MessageResponse.from(added.message()));
          case ChatEvent.TypingChanged typing ->
              new Outbound(
                  "typing.changed",
                  null,
                  new TypingChangedPayload(typing.roomId(), typing.userId(), typing.typing()));
        };
    return json.writeValueAsString(frame);
  }

  /** {@code null} for anything but a frame object, also for the JSON literal {@code null}. */
  private @Nullable Inbound parse(String frame) {
    try {
      return json.readValue(frame, Inbound.class);
    } catch (JacksonException malformed) {
      return null; // answered as invalid input, like the literal null
    }
  }

  private ChatCommand command(Inbound frame) {
    var requestId = frame.requestId();
    var payload = Objects.requireNonNullElseGet(frame.payload(), json::createObjectNode);
    return switch (Objects.requireNonNullElse(frame.type(), "")) {
      case "room.join" -> {
        var join = read(payload, JoinPayload.class);
        yield new ChatCommand.Join(requestId, required("roomId", join.roomId()), join.afterSeq());
      }
      case "room.leave" -> {
        var leave = read(payload, RoomPayload.class);
        yield new ChatCommand.Leave(requestId, required("roomId", leave.roomId()));
      }
      case "message.send" -> {
        var send = read(payload, SendPayload.class);
        var message =
            new PostMessage(
                required("roomId", send.roomId()),
                required("text", send.text()),
                send.clientMessageId());
        yield new ChatCommand.Send(requestId, message);
      }
      case "typing.set" -> {
        var typing = read(payload, TypingPayload.class);
        yield new ChatCommand.SetTyping(
            requestId, required("roomId", typing.roomId()), required("typing", typing.typing()));
      }
      default ->
          throw new InvalidInputException(
              "type", "must be room.join, room.leave, message.send or typing.set");
    };
  }

  /** Binds a payload; a value of the wrong type, like an invalid UUID, names its field. */
  private <T> T read(ObjectNode payload, Class<T> type) {
    try {
      return json.treeToValue(payload, type);
    } catch (JacksonException invalid) {
      var path = invalid.getPath();
      var field = path.isEmpty() ? null : path.getLast().getPropertyName();
      throw new InvalidInputException(Objects.requireNonNullElse(field, "payload"), "is invalid");
    }
  }

  private static <T> T required(String field, @Nullable T value) {
    if (value == null) {
      throw new InvalidInputException(field, "is required");
    }
    return value;
  }

  /** A client frame. Every part may be missing, clients can't be trusted. */
  record Inbound(@Nullable String type, @Nullable String requestId, @Nullable ObjectNode payload) {}

  record JoinPayload(@Nullable UUID roomId, @Nullable Long afterSeq) {}

  record RoomPayload(@Nullable UUID roomId) {}

  record SendPayload(
      @Nullable UUID roomId, @Nullable String text, @Nullable String clientMessageId) {}

  record TypingPayload(@Nullable UUID roomId, @Nullable Boolean typing) {}

  /** A server frame; events that answer no command have no {@code requestId}. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record Outbound(String type, @Nullable String requestId, Object payload) {}

  /** {@code messageId} and {@code seq} only for {@code message.send}. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record AckPayload(@Nullable UUID messageId, @Nullable Long seq) {}

  /** {@code errors} only for {@code invalid_argument}. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record ErrorPayload(String code, String message, @Nullable List<FieldViolation> errors) {}

  record TypingChangedPayload(UUID roomId, UUID userId, boolean typing) {}
}
