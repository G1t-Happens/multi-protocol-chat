package io.github.g1thappens.chat.api.request.graphql;

import io.github.g1thappens.chat.service.model.CursorPage;
import java.util.Collection;
import org.springframework.graphql.data.pagination.ConnectionAdapter;

/**
 * Exposes a {@link CursorPage} as a Relay connection: its items are the nodes, their cursors the
 * cursors of the edges. Pages only go forward, so there is never a previous page.
 */
final class CursorPageConnectionAdapter implements ConnectionAdapter {

  @Override
  public boolean supports(Class<?> containerType) {
    return CursorPage.class.isAssignableFrom(containerType);
  }

  @Override
  @SuppressWarnings("unchecked") // the interface leaves the item type to the caller
  public <T> Collection<T> getContent(Object container) {
    return (Collection<T>) page(container).items();
  }

  @Override
  public boolean hasPrevious(Object container) {
    return false;
  }

  @Override
  public boolean hasNext(Object container) {
    return page(container).hasNext();
  }

  @Override
  public String cursorAt(Object container, int index) {
    return page(container).cursors().get(index);
  }

  private static CursorPage<?> page(Object container) {
    return (CursorPage<?>) container;
  }
}
