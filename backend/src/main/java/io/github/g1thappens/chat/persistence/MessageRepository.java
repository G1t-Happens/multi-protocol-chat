package io.github.g1thappens.chat.persistence;

import io.github.g1thappens.chat.domain.Message;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MessageRepository extends JpaRepository<Message, UUID> {

  Optional<Message> findByIdAndRoomId(UUID id, UUID roomId);

  /** Finds an earlier send with the same idempotency key. */
  Optional<Message> findByRoomIdAndAuthorIdAndClientMessageId(
      UUID roomId, UUID authorId, String clientMessageId);

  /** First page of a room's messages, newest first. */
  @Query("select m from Message m where m.roomId = :roomId order by m.seq desc")
  List<Message> findNewest(UUID roomId, Limit limit);

  /** Next page of a room's messages: those older than {@code seq}, newest first. */
  @Query("select m from Message m where m.roomId = :roomId and m.seq < :seq order by m.seq desc")
  List<Message> findNewestBefore(UUID roomId, long seq, Limit limit);

  /** A room's messages with a sequence number strictly between the bounds, newest first. */
  @Query(
      """
      select m from Message m
      where m.roomId = :roomId and m.seq > :afterSeq and m.seq < :beforeSeq
      order by m.seq desc
      """)
  List<Message> findRange(UUID roomId, long afterSeq, long beforeSeq, Limit limit);
}
