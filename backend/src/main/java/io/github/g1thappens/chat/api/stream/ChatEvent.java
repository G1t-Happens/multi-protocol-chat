package io.github.g1thappens.chat.api.stream;

import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.MessageView;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What a bidirectional session sends to its client. */
public sealed interface ChatEvent {

  /** Confirms a command; for a sent message with its ID and sequence number. */
  record Ack(@Nullable String requestId, @Nullable UUID messageId, @Nullable Long seq)
      implements ChatEvent {

    static Ack of(@Nullable String requestId) {
      return new Ack(requestId, null, null);
    }
  }

  /** A command failed and the session stays open. {@code violations} only for invalid input. */
  record Failure(
      @Nullable String requestId, ErrorCode code, String message, List<FieldViolation> violations)
      implements ChatEvent {

    public Failure {
      violations = List.copyOf(violations);
    }
  }

  /** A message of a joined room, replayed or live. */
  record MessageAdded(MessageView message) implements ChatEvent {}

  /** Another user started or stopped typing in a joined room. */
  record TypingChanged(UUID roomId, UUID userId, boolean typing) implements ChatEvent {}
}
