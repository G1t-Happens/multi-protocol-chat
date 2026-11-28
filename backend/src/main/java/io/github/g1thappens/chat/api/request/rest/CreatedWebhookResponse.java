package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.CreatedWebhookView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** A webhook right after registration, with its secret, which {@code toString()} hides. */
record CreatedWebhookResponse(
    UUID id,
    UUID roomId,
    String url,
    boolean active,
    int consecutiveFailures,
    Instant createdAt,
    @Schema(
            description =
                "Signs the deliveries after Standard Webhooks; shown this once, keep it secret",
            example = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw")
        String secret) {

  static CreatedWebhookResponse from(CreatedWebhookView created) {
    var webhook = created.webhook();
    return new CreatedWebhookResponse(
        webhook.id(),
        webhook.roomId(),
        webhook.url(),
        webhook.active(),
        webhook.consecutiveFailures(),
        webhook.createdAt(),
        created.secret());
  }

  @Override
  public String toString() {
    return "CreatedWebhookResponse[id=%s, roomId=%s, url=%s, secret=***]"
        .formatted(id, roomId, url);
  }
}
