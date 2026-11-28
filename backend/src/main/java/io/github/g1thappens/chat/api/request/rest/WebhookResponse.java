package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.WebhookView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

record WebhookResponse(
    UUID id,
    UUID roomId,
    String url,
    @Schema(
            description =
                "false once five deliveries in a row failed or the receiver answered 410 Gone;"
                    + " delete the webhook and register it anew")
        boolean active,
    @Schema(description = "Deliveries that failed in a row since the last success")
        int consecutiveFailures,
    Instant createdAt) {

  static WebhookResponse from(WebhookView webhook) {
    return new WebhookResponse(
        webhook.id(),
        webhook.roomId(),
        webhook.url(),
        webhook.active(),
        webhook.consecutiveFailures(),
        webhook.createdAt());
  }
}
