package io.github.g1thappens.chat.service.model;

import org.jspecify.annotations.Nullable;

/**
 * Requests one page of a list.
 *
 * @param cursor opaque position from a previous page, or {@code null} for the first page
 */
public record PageQuery(int limit, @Nullable String cursor) {

  public PageQuery {
    if (limit < 1 || limit > Limits.PAGE_SIZE_MAX) {
      throw new InvalidInputException(
          "limit", "must be between 1 and %d".formatted(Limits.PAGE_SIZE_MAX));
    }
  }
}
