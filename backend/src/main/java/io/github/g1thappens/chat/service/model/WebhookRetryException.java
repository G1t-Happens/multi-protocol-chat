package io.github.g1thappens.chat.service.model;

import java.util.UUID;

/**
 * Deliveries of an event are still pending: an attempt failed in a way that may pass later, like a
 * timeout or a {@code 503}. The caller delivers the event again after a backoff, skipping the
 * settled deliveries.
 */
public final class WebhookRetryException extends RuntimeException {

  public WebhookRetryException(UUID eventId, int pending) {
    super("%d webhook deliveries of event %s are pending".formatted(pending, eventId));
  }
}
