package io.github.g1thappens.chat.service.model;

import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * One page of a list. Every item has its own cursor because Relay connections need one per edge;
 * the other protocols only use the cursor of the last item.
 */
public record CursorPage<T>(List<T> items, List<String> cursors, boolean hasNext) {

  public CursorPage {
    items = List.copyOf(items);
    cursors = List.copyOf(cursors);
    if (items.size() != cursors.size()) {
      throw new IllegalArgumentException("items and cursors must have the same size");
    }
  }

  /**
   * Expects {@code limit + 1} fetched rows; the extra row only signals that there's a next page.
   */
  public static <T> CursorPage<T> of(
      List<T> fetched, int limit, Function<? super T, String> cursorOf) {
    var items = fetched.subList(0, Math.min(fetched.size(), limit));
    return new CursorPage<>(items, items.stream().map(cursorOf).toList(), fetched.size() > limit);
  }

  public @Nullable String nextCursor() {
    return hasNext ? cursors.getLast() : null;
  }
}
