package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.RoomView;
import java.time.Instant;
import java.util.UUID;

record RoomResponse(UUID id, String name, UUID createdBy, Instant createdAt) {

  static RoomResponse from(RoomView room) {
    return new RoomResponse(room.id(), room.name(), room.createdBy(), room.createdAt());
  }
}
