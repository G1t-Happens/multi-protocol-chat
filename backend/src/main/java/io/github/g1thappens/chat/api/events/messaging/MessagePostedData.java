package io.github.g1thappens.chat.api.events.messaging;

import io.github.g1thappens.chat.service.model.MessageView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The data of the {@code message.posted} event: the message as stored. Fields only ever get added,
 * a change that breaks readers gets a new event type.
 */
record MessagePostedData(
    UUID messageId,
    UUID roomId,
    @Schema(description = "Gapless sequence number within the room, starting at 1") long seq,
    UUID authorId,
    String text,
    Instant createdAt) {

  /** Rejects data without a required field, so such an event counts as unreadable. */
  MessagePostedData {
    Objects.requireNonNull(messageId, "messageId");
    Objects.requireNonNull(roomId, "roomId");
    Objects.requireNonNull(authorId, "authorId");
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(createdAt, "createdAt");
  }

  static MessagePostedData from(MessageView message) {
    return new MessagePostedData(
        message.id(),
        message.roomId(),
        message.seq(),
        message.authorId(),
        message.text(),
        message.createdAt());
  }
}
