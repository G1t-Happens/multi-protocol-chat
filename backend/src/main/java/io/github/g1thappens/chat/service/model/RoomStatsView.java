package io.github.g1thappens.chat.service.model;

import io.github.g1thappens.chat.domain.RoomStats;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * How many messages a room has and when the latest one arrived. Counted from the room's events, so
 * it lags behind its messages by a moment.
 *
 * @param lastMessageAt the time of the latest message, or {@code null} if none is counted yet
 */
public record RoomStatsView(UUID roomId, long messageCount, @Nullable Instant lastMessageAt) {

  public static RoomStatsView from(RoomStats stats) {
    return new RoomStatsView(stats.getRoomId(), stats.getMessageCount(), stats.getLastMessageAt());
  }

  /** Statistics of a room whose messages aren't counted yet. */
  public static RoomStatsView empty(UUID roomId) {
    return new RoomStatsView(roomId, 0, null);
  }
}
