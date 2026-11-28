package io.github.g1thappens.chat.service.model;

import java.util.UUID;

/**
 * Element of a room subscription. Messages arrive exactly once, in sequence order and without gaps,
 * replayed or live; typing signals are fleeting and best effort.
 */
public sealed interface RoomEvent {

  UUID roomId();

  /** A stored message of the room. */
  record MessageAdded(MessageView message) implements RoomEvent {

    @Override
    public UUID roomId() {
      return message.roomId();
    }
  }

  /** A user started or stopped typing in the room. Never stored. */
  record TypingChanged(UUID roomId, UUID userId, boolean typing) implements RoomEvent {}
}
