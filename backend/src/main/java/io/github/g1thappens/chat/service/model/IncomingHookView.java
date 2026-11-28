package io.github.g1thappens.chat.service.model;

import io.github.g1thappens.chat.domain.IncomingHook;
import java.time.Instant;
import java.util.UUID;

/**
 * An incoming hook, without its secret.
 *
 * @param createdBy the user in whose name the messages of the hook appear
 */
public record IncomingHookView(UUID id, UUID roomId, UUID createdBy, Instant createdAt) {

  public static IncomingHookView from(IncomingHook hook) {
    return new IncomingHookView(
        hook.getId(), hook.getRoomId(), hook.getCreatedBy(), hook.getCreatedAt());
  }
}
