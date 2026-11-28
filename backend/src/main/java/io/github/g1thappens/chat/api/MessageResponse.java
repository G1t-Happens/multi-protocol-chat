package io.github.g1thappens.chat.api;

import io.github.g1thappens.chat.service.model.MessageView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** JSON form of a message, the same in REST responses, SSE events and WebSocket frames. */
public record MessageResponse(
    UUID id,
    UUID roomId,
    @Schema(description = "Gapless sequence number within the room, starting at 1") long seq,
    UUID authorId,
    String text,
    @Nullable String clientMessageId,
    Instant createdAt) {

  public static MessageResponse from(MessageView message) {
    return new MessageResponse(
        message.id(),
        message.roomId(),
        message.seq(),
        message.authorId(),
        message.text(),
        message.clientMessageId(),
        message.createdAt());
  }
}
