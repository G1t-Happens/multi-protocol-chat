package io.github.g1thappens.chat.api.stream;

import io.github.g1thappens.chat.service.model.PostMessage;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What the client of a bidirectional session asks for. Transports parse their wire format into
 * these commands and check the required fields on the way; {@link PostMessage} checks the content
 * of a message.
 */
public sealed interface ChatCommand {

  /** Chosen by the client to match answers to commands, may be omitted. */
  @Nullable String requestId();

  /** Subscribes to a room, after the message {@code afterSeq} if given, otherwise to new ones. */
  record Join(@Nullable String requestId, UUID roomId, @Nullable Long afterSeq)
      implements ChatCommand {}

  /** Unsubscribes from a room. */
  record Leave(@Nullable String requestId, UUID roomId) implements ChatCommand {}

  /** Sends a message; the ack carries its ID and sequence number. */
  record Send(@Nullable String requestId, PostMessage message) implements ChatCommand {}

  /** Shows or hides the user's typing indicator in a joined room. Not acknowledged. */
  record SetTyping(@Nullable String requestId, UUID roomId, boolean typing)
      implements ChatCommand {}
}
