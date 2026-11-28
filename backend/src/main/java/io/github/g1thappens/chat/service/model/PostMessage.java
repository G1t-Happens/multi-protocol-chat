package io.github.g1thappens.chat.service.model;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Sends a message. Only valid instances can be created.
 *
 * @param clientMessageId optional idempotency key chosen by the client; a retry with the same key
 *     and text returns the original message instead of storing a duplicate
 */
public record PostMessage(UUID roomId, String text, @Nullable String clientMessageId) {

  public PostMessage {
    Require.present("roomId", roomId);
    Require.text("text", text, Limits.MESSAGE_TEXT_MAX);
    if (clientMessageId != null) {
      Require.text("clientMessageId", clientMessageId, Limits.CLIENT_MESSAGE_ID_MAX);
    }
  }
}
