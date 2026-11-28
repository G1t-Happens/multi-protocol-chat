package io.github.g1thappens.chat.persistence;

import io.github.g1thappens.chat.domain.Webhook;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface WebhookRepository extends JpaRepository<Webhook, UUID> {

  Optional<Webhook> findByIdAndRoomId(UUID id, UUID roomId);

  List<Webhook> findByRoomId(UUID roomId);

  long countByRoomId(UUID roomId);

  /** The webhooks of a room, newest first. A room has only a few, so there are no pages. */
  @Query("select w from Webhook w where w.roomId = :roomId order by w.createdAt desc, w.id desc")
  List<Webhook> findNewest(UUID roomId);

  /** Loads the webhook and locks its row until the surrounding transaction ends. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select w from Webhook w where w.id = :id")
  Optional<Webhook> findForUpdate(UUID id);
}
