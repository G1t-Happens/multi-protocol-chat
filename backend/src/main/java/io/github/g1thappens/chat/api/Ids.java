package io.github.g1thappens.chat.api;

import io.github.g1thappens.chat.service.model.InvalidInputException;
import java.util.UUID;

/** IDs that arrive as text, like Protobuf strings or GraphQL IDs. */
public final class Ids {

  private Ids() {}

  /**
   * Parses an ID and names the field it came from if it's invalid.
   *
   * @param field name of the field, e.g. {@code roomId}
   * @throws InvalidInputException if the value is not a UUID, also if it's empty
   */
  public static UUID parse(String field, String value) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException notUuid) {
      throw new InvalidInputException(field, "must be a UUID");
    }
  }
}
