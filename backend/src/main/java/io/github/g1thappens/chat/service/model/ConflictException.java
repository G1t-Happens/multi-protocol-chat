package io.github.g1thappens.chat.service.model;

/** The request contradicts existing state, for example a room name that is already taken. */
public final class ConflictException extends ChatException {

  public ConflictException(String message) {
    super(message);
  }
}
