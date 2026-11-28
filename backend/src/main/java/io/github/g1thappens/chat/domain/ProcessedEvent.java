package io.github.g1thappens.chat.domain;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * An event that a consumer has applied. The broker delivers at least once, and a consumer that
 * records the event in the same transaction can detect a redelivery and skip it.
 */
@Entity
@Table(name = "processed_events")
@Immutable
public class ProcessedEvent {

  @EmbeddedId private Key key;

  private Instant processedAt;

  @SuppressWarnings("NullAway.Init")
  protected ProcessedEvent() {} // for JPA, only ProcessedEventRepository writes rows

  public Key getKey() {
    return key;
  }

  public Instant getProcessedAt() {
    return processedAt;
  }

  /** The consumer, e.g. {@code stats}, and the ID of the event it applied. */
  @Embeddable
  public record Key(String consumer, UUID eventId) implements Serializable {}
}
