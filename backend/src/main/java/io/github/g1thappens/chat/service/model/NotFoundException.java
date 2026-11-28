package io.github.g1thappens.chat.service.model;

import java.util.UUID;

/** The addressed resource does not exist. */
public final class NotFoundException extends ChatException {

  public NotFoundException(String resource, UUID id) {
    super("%s %s not found".formatted(resource, id));
  }
}
