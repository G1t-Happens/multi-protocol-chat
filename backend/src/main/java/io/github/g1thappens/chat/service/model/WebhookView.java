package io.github.g1thappens.chat.service.model;

import io.github.g1thappens.chat.domain.Webhook;
import java.time.Instant;
import java.util.UUID;

/**
 * An outgoing webhook, without its secret.
 *
 * @param active {@code false} once its deliveries failed too often, or the receiver answered {@code
 *     410 Gone}
 * @param consecutiveFailures deliveries that failed in a row since the last success
 */
public record WebhookView(
    UUID id, UUID roomId, String url, boolean active, int consecutiveFailures, Instant createdAt) {

  public static WebhookView from(Webhook webhook) {
    return new WebhookView(
        webhook.getId(),
        webhook.getRoomId(),
        webhook.getUrl(),
        webhook.isActive(),
        webhook.getConsecutiveFailures(),
        webhook.getCreatedAt());
  }
}
