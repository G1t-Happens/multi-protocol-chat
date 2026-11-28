package io.github.g1thappens.chat.service.model;

/** Creates a public room. Only valid instances can be created. */
public record CreateRoom(String name) {

  public CreateRoom {
    Require.text("name", name, Limits.ROOM_NAME_MAX);
  }
}
