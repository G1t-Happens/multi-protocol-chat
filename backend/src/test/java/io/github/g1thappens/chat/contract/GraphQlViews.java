package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.RoomView;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The selections the GraphQL clients ask for and the shapes they come back in, read into the views
 * that the contracts compare. In GraphQL a reference to a user or room is an object, of which the
 * clients select the ID.
 */
final class GraphQlViews {

  static final String ROOM_FIELDS = "id name createdBy { id } createdAt";
  static final String MESSAGE_FIELDS =
      "id seq room { id } author { id } text clientMessageId createdAt";

  private GraphQlViews() {}

  record Ref(UUID id) {}

  record Room(UUID id, String name, Ref createdBy, Instant createdAt) {

    RoomView view() {
      return new RoomView(id, name, createdBy.id(), createdAt);
    }
  }

  record Message(
      UUID id,
      long seq,
      Ref room,
      Ref author,
      String text,
      @Nullable String clientMessageId,
      Instant createdAt) {

    MessageView view() {
      return new MessageView(id, room.id(), seq, author.id(), text, clientMessageId, createdAt);
    }
  }

  /** A Relay connection of messages, as far as the clients select it. */
  record MessageConnection(List<Edge> edges, PageInfo pageInfo) {

    Page<MessageView> page() {
      return new Page<>(
          edges.stream().map(edge -> edge.node().view()).toList(),
          pageInfo.hasNextPage() ? pageInfo.endCursor() : null);
    }

    record Edge(Message node) {}

    record PageInfo(boolean hasNextPage, @Nullable String endCursor) {}
  }
}
