package io.github.g1thappens.chat.persistence;

import io.github.g1thappens.chat.domain.IncomingHook;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface IncomingHookRepository extends JpaRepository<IncomingHook, UUID> {

  Optional<IncomingHook> findByIdAndRoomId(UUID id, UUID roomId);

  long countByRoomId(UUID roomId);

  /** The incoming hooks of a room, newest first. A room has only a few, so there are no pages. */
  @Query(
      "select h from IncomingHook h where h.roomId = :roomId order by h.createdAt desc, h.id desc")
  List<IncomingHook> findNewest(UUID roomId);
}
