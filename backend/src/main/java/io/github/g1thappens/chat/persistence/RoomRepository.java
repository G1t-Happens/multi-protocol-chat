package io.github.g1thappens.chat.persistence;

import io.github.g1thappens.chat.domain.Room;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface RoomRepository extends JpaRepository<Room, UUID> {

  /** Loads the room and locks its row until the surrounding transaction ends. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from Room r where r.id = :id")
  Optional<Room> findForUpdate(UUID id);

  /** Sequence number of the room's newest message, 0 without messages; empty without the room. */
  @Query("select r.lastMessageSeq from Room r where r.id = :id")
  Optional<Long> findLastMessageSeq(UUID id);

  /** First page of rooms, newest first. */
  @Query("select r from Room r order by r.createdAt desc, r.id desc")
  List<Room> findNewest(Limit limit);

  /** Next page of rooms: those after the given position in newest-first order. */
  @Query(
      """
      select r from Room r
      where (r.createdAt, r.id) < (:createdAt, :id)
      order by r.createdAt desc, r.id desc
      """)
  List<Room> findNewestBefore(Instant createdAt, UUID id, Limit limit);
}
