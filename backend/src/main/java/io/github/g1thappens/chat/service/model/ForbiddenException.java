package io.github.g1thappens.chat.service.model;

/**
 * The user may not do this, for example manage the webhooks of a room that someone else created.
 */
public final class ForbiddenException extends ChatException {

  public ForbiddenException(String message) {
    super(message);
  }
}
