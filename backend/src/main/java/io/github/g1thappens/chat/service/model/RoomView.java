package io.github.g1thappens.chat.service.model;

import io.github.g1thappens.chat.domain.Room;
import java.time.Instant;
import java.util.UUID;

/** A public room. */
public record RoomView(UUID id, String name, UUID createdBy, Instant createdAt) {

  public static RoomView from(Room room) {
    return new RoomView(room.getId(), room.getName(), room.getCreatedBy(), room.getCreatedAt());
  }
}
