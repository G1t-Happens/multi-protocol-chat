package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.domain.RoomStats;
import io.github.g1thappens.chat.persistence.ProcessedEventRepository;
import io.github.g1thappens.chat.persistence.RoomRepository;
import io.github.g1thappens.chat.persistence.RoomStatsRepository;
import io.github.g1thappens.chat.service.model.NotFoundException;
import io.github.g1thappens.chat.service.model.RoomStatsView;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Room statistics: a read model counted from the events of posted messages, so it lags behind the
 * messages by a moment (eventual consistency).
 */
@Service
public class RoomStatsService {

  /** Name under which this consumer records the events it applied. */
  private static final String CONSUMER = "stats";

  private final RoomStatsRepository stats;
  private final ProcessedEventRepository processedEvents;
  private final RoomRepository rooms;
  private final Clock clock;

  public RoomStatsService(
      RoomStatsRepository stats,
      ProcessedEventRepository processedEvents,
      RoomRepository rooms,
      Clock clock) {
    this.stats = stats;
    this.processedEvents = processedEvents;
    this.rooms = rooms;
    this.clock = clock;
  }

  /**
   * Counts a posted message once, however often its event arrives, since the event is recorded as
   * processed in the same transaction.
   *
   * @param messageAt when the message was posted
   * @return {@code true} if the message was counted now, {@code false} if its event was applied
   *     before
   */
  @Transactional
  public boolean apply(UUID eventId, UUID roomId, Instant messageAt) {
    if (processedEvents.insertIfAbsent(CONSUMER, eventId, clock.instant()) == 0) {
      return false;
    }
    stats.countMessage(roomId, messageAt);
    return true;
  }

  /**
   * Returns the statistics of a room; a room without counted messages has a count of 0.
   *
   * @throws NotFoundException if the room does not exist
   */
  @Transactional(readOnly = true)
  public RoomStatsView get(UUID roomId) {
    if (!rooms.existsById(roomId)) {
      throw new NotFoundException("Room", roomId);
    }
    return stats
        .findById(roomId)
        .map(RoomStatsView::from)
        .orElseGet(() -> RoomStatsView.empty(roomId));
  }

  /**
   * The statistics of the given rooms by their ID, in one query, for callers that resolve many
   * rooms at once. Every given ID has statistics, empty ones if nothing is counted yet.
   */
  @Transactional(readOnly = true)
  public Map<UUID, RoomStatsView> findAll(Set<UUID> roomIds) {
    var counted =
        stats.findAllById(roomIds).stream()
            .collect(Collectors.toMap(RoomStats::getRoomId, RoomStatsView::from));
    return roomIds.stream()
        .collect(
            Collectors.toUnmodifiableMap(
                Function.identity(),
                roomId -> counted.getOrDefault(roomId, RoomStatsView.empty(roomId))));
  }
}
