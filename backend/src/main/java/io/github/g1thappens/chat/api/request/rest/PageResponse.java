package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.CursorPage;
import io.github.g1thappens.chat.service.model.Limits;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/** Envelope of every list, even a short one. */
record PageResponse<T>(
    List<T> items,
    @Schema(description = "Pass as cursor to get the next page; null on the last page")
        @Nullable String nextCursor) {

  /** Default of the {@code limit} query parameter of all lists. */
  static final String DEFAULT_LIMIT = "" + Limits.PAGE_SIZE_DEFAULT;

  static <V, T> PageResponse<T> from(CursorPage<V> page, Function<? super V, T> mapper) {
    return new PageResponse<>(page.items().stream().map(mapper).toList(), page.nextCursor());
  }

  /** A short list that always fits on one page, like the webhooks of a room. */
  static <V, T> PageResponse<T> all(List<V> items, Function<? super V, T> mapper) {
    return new PageResponse<>(items.stream().map(mapper).toList(), null);
  }
}
