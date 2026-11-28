package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.domain.Room;
import io.github.g1thappens.chat.persistence.RoomRepository;
import io.github.g1thappens.chat.service.model.ConflictException;
import io.github.g1thappens.chat.service.model.CreateRoom;
import io.github.g1thappens.chat.service.model.CursorPage;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.NotFoundException;
import io.github.g1thappens.chat.service.model.PageQuery;
import io.github.g1thappens.chat.service.model.RoomView;
import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates, reads and lists the public rooms. */
@Service
public class RoomService {

  private final RoomRepository rooms;
  private final Clock clock;

  public RoomService(RoomRepository rooms, Clock clock) {
    this.rooms = rooms;
    this.clock = clock;
  }

  /**
   * Creates a public room owned by the given user.
   *
   * @throws ConflictException if the name is already taken
   */
  @Transactional
  public RoomView create(UUID userId, CreateRoom command) {
    try {
      return RoomView.from(rooms.saveAndFlush(new Room(command.name(), userId, clock.instant())));
    } catch (DataIntegrityViolationException exception) {
      if (DatabaseConstraints.violates(exception, "rooms_name_key")) {
        throw new ConflictException("Room name %s is already taken".formatted(command.name()));
      }
      throw exception;
    }
  }

  /**
   * Returns the room with the given ID.
   *
   * @throws NotFoundException if the room does not exist
   */
  @Transactional(readOnly = true)
  public RoomView get(UUID roomId) {
    return rooms
        .findById(roomId)
        .map(RoomView::from)
        .orElseThrow(() -> new NotFoundException("Room", roomId));
  }

  /**
   * The rooms with the given IDs by their ID, in one query, for callers that resolve many
   * references at once. Unknown IDs are just missing.
   */
  @Transactional(readOnly = true)
  public Map<UUID, RoomView> findAll(Set<UUID> roomIds) {
    return rooms.findAllById(roomIds).stream()
        .collect(Collectors.toUnmodifiableMap(Room::getId, RoomView::from));
  }

  /**
   * Lists all rooms, newest first.
   *
   * @throws InvalidInputException if the cursor is invalid
   */
  @Transactional(readOnly = true)
  public CursorPage<RoomView> list(PageQuery page) {
    var cursor = page.cursor();
    var after = cursor == null ? null : CursorCodec.decodePosition(cursor);
    var limit = Limit.of(page.limit() + 1);
    var rows =
        after == null
            ? rooms.findNewest(limit)
            : rooms.findNewestBefore(after.createdAt(), after.id(), limit);
    return CursorPage.of(
        rows.stream().map(RoomView::from).toList(),
        page.limit(),
        room -> CursorCodec.encode(new CursorCodec.Position(room.createdAt(), room.id())));
  }
}
