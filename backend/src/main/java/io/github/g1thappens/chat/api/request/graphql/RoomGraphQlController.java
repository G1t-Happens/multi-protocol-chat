package io.github.g1thappens.chat.api.request.graphql;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.Ids;
import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomService;
import io.github.g1thappens.chat.service.RoomStatsService;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.CreateRoom;
import io.github.g1thappens.chat.service.model.CursorPage;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.PageQuery;
import io.github.g1thappens.chat.service.model.RoomStatsView;
import io.github.g1thappens.chat.service.model.RoomView;
import io.github.g1thappens.chat.service.model.UserView;
import java.security.Principal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

/** Schema fields that lead to rooms, and the fields of a room. */
@Controller
class RoomGraphQlController {

  private final RoomService rooms;
  private final MessageService messages;
  private final UserService users;
  private final RoomStatsService roomStats;

  RoomGraphQlController(
      RoomService rooms, MessageService messages, UserService users, RoomStatsService roomStats) {
    this.rooms = rooms;
    this.messages = messages;
    this.users = users;
    this.roomStats = roomStats;
  }

  @QueryMapping
  CursorPage<RoomView> rooms(@Argument int first, @Argument @Nullable String after) {
    return rooms.list(new PageQuery(first, after));
  }

  @QueryMapping
  RoomView room(@Argument String id) {
    return rooms.get(Ids.parse("id", id));
  }

  @MutationMapping
  RoomView createRoom(@Argument CreateRoomInput input, Principal principal) {
    return rooms.create(CurrentUser.id(principal), new CreateRoom(input.name()));
  }

  /**
   * One query for the creators of all rooms in a response, however many there are. Resolved room by
   * room, a page of rooms would cost a query per room.
   */
  @BatchMapping(typeName = "Room")
  List<@Nullable UserView> createdBy(List<RoomView> rooms) {
    var creators =
        users.findAll(rooms.stream().map(RoomView::createdBy).collect(Collectors.toSet()));
    return rooms.stream().<@Nullable UserView>map(room -> creators.get(room.createdBy())).toList();
  }

  /**
   * Not batched on purpose, since every room has a page of its own. The complexity limit bounds how
   * many rooms a request may ask for messages.
   */
  @SchemaMapping(typeName = "Room")
  CursorPage<MessageView> messages(
      RoomView room, @Argument int first, @Argument @Nullable String after) {
    return messages.list(room.id(), new PageQuery(first, after));
  }

  /** One query for the statistics of all rooms in a response, like for their creators. */
  @BatchMapping(typeName = "Room")
  List<RoomStatsView> stats(List<RoomView> rooms) {
    var statsByRoom =
        roomStats.findAll(rooms.stream().map(RoomView::id).collect(Collectors.toSet()));
    // the service returns statistics for every room, empty ones if nothing is counted yet
    return rooms.stream().map(room -> Objects.requireNonNull(statsByRoom.get(room.id()))).toList();
  }

  @SchemaMapping(typeName = "Room")
  OffsetDateTime createdAt(RoomView room) {
    return room.createdAt().atOffset(ZoneOffset.UTC);
  }

  @SchemaMapping(typeName = "RoomStats")
  @Nullable OffsetDateTime lastMessageAt(RoomStatsView stats) {
    var lastMessageAt = stats.lastMessageAt();
    return lastMessageAt == null ? null : lastMessageAt.atOffset(ZoneOffset.UTC);
  }

  record CreateRoomInput(String name) {}
}
