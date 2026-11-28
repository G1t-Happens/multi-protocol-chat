package io.github.g1thappens.chat.service.model;

import io.github.g1thappens.chat.domain.DeliveryStatus;
import io.github.g1thappens.chat.domain.WebhookDelivery;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The delivery of one event to a webhook, with the outcome of its latest attempt.
 *
 * @param id the {@code webhook-id} header of every attempt
 * @param lastStatusCode the status of the latest answer, or {@code null} if there was none
 * @param lastError why the latest attempt got no answer, e.g. a timeout
 */
public record WebhookDeliveryView(
    UUID id,
    UUID webhookId,
    UUID eventId,
    Status status,
    int attempts,
    @Nullable Integer lastStatusCode,
    @Nullable String lastError,
    Instant createdAt,
    Instant updatedAt) {

  /**
   * Where a delivery stands. Adapters don't see domain types, so this repeats the domain status.
   */
  public enum Status {
    PENDING,
    SUCCESS,
    FAILED;

    static Status of(DeliveryStatus status) {
      return switch (status) {
        case PENDING -> PENDING;
        case SUCCESS -> SUCCESS;
        case FAILED -> FAILED;
      };
    }
  }

  public static WebhookDeliveryView from(WebhookDelivery delivery) {
    return new WebhookDeliveryView(
        delivery.getId(),
        delivery.getWebhookId(),
        delivery.getEventId(),
        Status.of(delivery.getStatus()),
        delivery.getAttempts(),
        delivery.getLastStatusCode(),
        delivery.getLastError(),
        delivery.getCreatedAt(),
        delivery.getUpdatedAt());
  }
}
