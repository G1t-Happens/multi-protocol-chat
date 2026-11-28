package io.github.g1thappens.chat.persistence;

import io.github.g1thappens.chat.domain.ProcessedEvent;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ProcessedEventRepository
    extends JpaRepository<ProcessedEvent, ProcessedEvent.Key> {

  /**
   * Records that the consumer applies the event, unless it did before.
   *
   * @return 1 if the event is new to the consumer, 0 if it was recorded before
   */
  @Modifying
  @Query(
      value =
          """
          insert into processed_events (consumer, event_id, processed_at)
          values (:consumer, :eventId, :processedAt)
          on conflict do nothing
          """,
      nativeQuery = true)
  int insertIfAbsent(String consumer, UUID eventId, Instant processedAt);
}
