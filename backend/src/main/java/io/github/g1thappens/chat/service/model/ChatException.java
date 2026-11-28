package io.github.g1thappens.chat.service.model;

import java.util.Objects;

/**
 * An expected failure of a use case, such as an unknown room. It's a result for the caller, not a
 * bug, so it's never logged.
 *
 * <p>The hierarchy is sealed: adapters map it to the error codes of the API with an exhaustive
 * switch, so a new kind of failure doesn't compile until it has an error code.
 */
public abstract sealed class ChatException extends RuntimeException
    permits InvalidInputException,
        InvalidSignatureException,
        ForbiddenException,
        NotFoundException,
        ConflictException {

  ChatException(String message) {
    super(message);
  }

  /** Never {@code null}, every failure explains itself to the client. */
  @Override
  public String getMessage() {
    return Objects.requireNonNull(super.getMessage());
  }
}
