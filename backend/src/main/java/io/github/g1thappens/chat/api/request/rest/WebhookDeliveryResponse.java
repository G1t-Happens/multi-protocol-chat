package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.WebhookDeliveryView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record WebhookDeliveryResponse(
    @Schema(description = "The webhook-id header of every attempt") UUID id,
    @Schema(description = "ID of the event, the id of the CloudEvent") UUID eventId,
    WebhookDeliveryView.Status status,
    int attempts,
    @Schema(description = "Status of the latest answer; null if there was none")
        @Nullable Integer lastStatusCode,
    @Schema(description = "Why the latest attempt got no answer, for example a timeout")
        @Nullable String lastError,
    Instant createdAt,
    Instant updatedAt) {

  static WebhookDeliveryResponse from(WebhookDeliveryView delivery) {
    return new WebhookDeliveryResponse(
        delivery.id(),
        delivery.eventId(),
        delivery.status(),
        delivery.attempts(),
        delivery.lastStatusCode(),
        delivery.lastError(),
        delivery.createdAt(),
        delivery.updatedAt());
  }
}
