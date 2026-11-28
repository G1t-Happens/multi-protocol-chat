package io.github.g1thappens.chat.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * An outgoing webhook: every message of its room is posted to the URL, signed with the secret. A
 * webhook whose deliveries keep failing deactivates itself; it gets deleted and registered again
 * instead of reactivated.
 */
@Entity
@Table(name = "webhooks")
public class Webhook {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  @SuppressWarnings("NullAway.Init") // assigned by Hibernate on persist
  private UUID id;

  private UUID roomId;
  private String url;
  private String secret;
  private boolean active;
  private int consecutiveFailures;
  private Instant createdAt;

  @SuppressWarnings("NullAway.Init")
  protected Webhook() {} // for JPA

  public Webhook(UUID roomId, String url, String secret, Instant createdAt) {
    this.roomId = roomId;
    this.url = url;
    this.secret = secret;
    this.active = true;
    this.createdAt = createdAt;
  }

  /** A delivery succeeded, so the receiver works again. */
  public void recordSuccess() {
    consecutiveFailures = 0;
  }

  /**
   * A delivery failed for good. The webhook deactivates itself once {@code threshold} deliveries in
   * a row have failed.
   */
  public void recordFailure(int threshold) {
    consecutiveFailures++;
    if (consecutiveFailures >= threshold) {
      active = false;
    }
  }

  /**
   * The receiver answered {@code 410 Gone} and wants no more webhooks, so the webhook deactivates
   * itself right away, as Standard Webhooks recommends.
   */
  public void recordGone() {
    consecutiveFailures++;
    active = false;
  }

  public UUID getId() {
    return id;
  }

  public UUID getRoomId() {
    return roomId;
  }

  public String getUrl() {
    return url;
  }

  public String getSecret() {
    return secret;
  }

  public boolean isActive() {
    return active;
  }

  public int getConsecutiveFailures() {
    return consecutiveFailures;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
