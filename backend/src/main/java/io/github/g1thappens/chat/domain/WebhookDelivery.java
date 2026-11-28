package io.github.g1thappens.chat.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/**
 * The delivery of one event to one webhook, with the outcome of its latest attempt. Its ID is the
 * {@code webhook-id} header of every attempt, so the receiver can detect a repeated delivery.
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  @SuppressWarnings("NullAway.Init") // assigned by Hibernate on persist
  private UUID id;

  private UUID webhookId;
  private UUID eventId;

  @Enumerated(EnumType.STRING)
  private DeliveryStatus status;

  private int attempts;
  private @Nullable Integer lastStatusCode;
  private @Nullable String lastError;
  private Instant createdAt;
  private Instant updatedAt;

  @SuppressWarnings("NullAway.Init")
  protected WebhookDelivery() {} // for JPA

  public WebhookDelivery(UUID webhookId, UUID eventId, Instant createdAt) {
    this.webhookId = webhookId;
    this.eventId = eventId;
    this.status = DeliveryStatus.PENDING;
    this.createdAt = createdAt;
    this.updatedAt = createdAt;
  }

  /**
   * Records the outcome of an attempt: the status code of the answer, or why there was none. The
   * caller then settles the delivery or leaves it pending for another attempt.
   *
   * @throws IllegalStateException if the delivery is settled already
   */
  public void recordAttempt(@Nullable Integer statusCode, @Nullable String error, Instant at) {
    requirePending();
    attempts++;
    lastStatusCode = statusCode;
    lastError = error;
    updatedAt = at;
  }

  /**
   * Settles the delivery as accepted by the receiver.
   *
   * @throws IllegalStateException if the delivery is settled already
   */
  public void markSucceeded(Instant at) {
    requirePending();
    status = DeliveryStatus.SUCCESS;
    updatedAt = at;
  }

  /**
   * Gives up the delivery; the outcome of the last attempt stays as the reason.
   *
   * @throws IllegalStateException if the delivery is settled already
   */
  public void markFailed(Instant at) {
    requirePending();
    status = DeliveryStatus.FAILED;
    updatedAt = at;
  }

  public boolean isPending() {
    return status == DeliveryStatus.PENDING;
  }

  public UUID getId() {
    return id;
  }

  public UUID getWebhookId() {
    return webhookId;
  }

  public UUID getEventId() {
    return eventId;
  }

  public DeliveryStatus getStatus() {
    return status;
  }

  public int getAttempts() {
    return attempts;
  }

  public @Nullable Integer getLastStatusCode() {
    return lastStatusCode;
  }

  public @Nullable String getLastError() {
    return lastError;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  /** A settled delivery is final: never attempted, settled or given up again. */
  private void requirePending() {
    if (status != DeliveryStatus.PENDING) {
      throw new IllegalStateException("Delivery %s is settled already".formatted(id));
    }
  }
}
