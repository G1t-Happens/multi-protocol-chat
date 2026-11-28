package io.github.g1thappens.chat.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * The statistics of a room: a read model that the consumer of message events counts up with one
 * atomic statement. It lags behind the messages by a moment and only exists once a message of the
 * room has been counted.
 */
@Entity
@Table(name = "room_stats")
@Immutable
public class RoomStats {

  @Id private UUID roomId;

  private long messageCount;
  private Instant lastMessageAt;

  @SuppressWarnings("NullAway.Init")
  protected RoomStats() {} // for JPA, only RoomStatsRepository#countMessage writes rows

  public UUID getRoomId() {
    return roomId;
  }

  public long getMessageCount() {
    return messageCount;
  }

  public Instant getLastMessageAt() {
    return lastMessageAt;
  }
}
