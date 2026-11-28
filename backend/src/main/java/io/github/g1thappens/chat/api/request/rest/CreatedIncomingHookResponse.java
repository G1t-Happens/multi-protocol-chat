package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.CreatedIncomingHookView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** An incoming hook right after creation, with its secret, which {@code toString()} hides. */
record CreatedIncomingHookResponse(
    UUID id,
    UUID roomId,
    UUID createdBy,
    Instant createdAt,
    @Schema(description = "Where the sender posts its signed messages") String url,
    @Schema(
            description =
                "Signs the messages of the sender after Standard Webhooks; shown this once, keep it"
                    + " secret",
            example = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw")
        String secret) {

  static CreatedIncomingHookResponse from(CreatedIncomingHookView created) {
    var hook = created.hook();
    return new CreatedIncomingHookResponse(
        hook.id(),
        hook.roomId(),
        hook.createdBy(),
        hook.createdAt(),
        IncomingHookResponse.urlOf(hook),
        created.secret());
  }

  @Override
  public String toString() {
    return "CreatedIncomingHookResponse[id=%s, roomId=%s, url=%s, secret=***]"
        .formatted(id, roomId, url);
  }
}
