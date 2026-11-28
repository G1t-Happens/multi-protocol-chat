package io.github.g1thappens.chat.persistence;

import io.github.g1thappens.chat.domain.RoomStats;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RoomStatsRepository extends JpaRepository<RoomStats, UUID> {

  /**
   * Counts a message of the room in one atomic statement, which creates the row on the first
   * message. Messages may be counted out of order, so the latest time wins.
   */
  @Modifying
  @Query(
      value =
          """
          insert into room_stats (room_id, message_count, last_message_at)
          values (:roomId, 1, :messageAt)
          on conflict (room_id) do update
          set message_count = room_stats.message_count + 1,
              last_message_at = greatest(room_stats.last_message_at, excluded.last_message_at)
          """,
      nativeQuery = true)
  int countMessage(UUID roomId, Instant messageAt);
}
