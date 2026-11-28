package io.github.g1thappens.chat.service.model;

import io.github.g1thappens.chat.domain.Message;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A stored message. It carries the sender's {@code clientMessageId}, so a client can match the
 * message to its optimistic entry when it comes back through a stream.
 */
public record MessageView(
    UUID id,
    UUID roomId,
    long seq,
    UUID authorId,
    String text,
    @Nullable String clientMessageId,
    Instant createdAt) {

  public static MessageView from(Message message) {
    return new MessageView(
        message.getId(),
        message.getRoomId(),
        message.getSeq(),
        message.getAuthorId(),
        message.getText(),
        message.getClientMessageId(),
        message.getCreatedAt());
  }
}
