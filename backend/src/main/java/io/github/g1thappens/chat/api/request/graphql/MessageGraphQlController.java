package io.github.g1thappens.chat.api.request.graphql;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.Ids;
import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomService;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.PostMessage;
import io.github.g1thappens.chat.service.model.RoomView;
import io.github.g1thappens.chat.service.model.UserView;
import java.security.Principal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

/**
 * Sending messages, and the fields of a message. References are loaded in batches: one query for
 * the authors and one for the rooms of all messages in a response, also for every message that a
 * subscription delivers.
 */
@Controller
class MessageGraphQlController {

  private final MessageService messages;
  private final UserService users;
  private final RoomService rooms;

  MessageGraphQlController(MessageService messages, UserService users, RoomService rooms) {
    this.messages = messages;
    this.users = users;
    this.rooms = rooms;
  }

  @MutationMapping
  MessageView postMessage(@Argument PostMessageInput input, Principal principal) {
    var roomId = Ids.parse("roomId", input.roomId());
    var command = new PostMessage(roomId, input.text(), input.clientMessageId());
    return messages.post(CurrentUser.id(principal), command);
  }

  @BatchMapping(typeName = "Message")
  List<@Nullable UserView> author(List<MessageView> messages) {
    var authors =
        users.findAll(messages.stream().map(MessageView::authorId).collect(Collectors.toSet()));
    return messages.stream()
        .<@Nullable UserView>map(message -> authors.get(message.authorId()))
        .toList();
  }

  @BatchMapping(typeName = "Message")
  List<@Nullable RoomView> room(List<MessageView> messages) {
    var roomsById =
        rooms.findAll(messages.stream().map(MessageView::roomId).collect(Collectors.toSet()));
    return messages.stream()
        .<@Nullable RoomView>map(message -> roomsById.get(message.roomId()))
        .toList();
  }

  @SchemaMapping(typeName = "Message")
  OffsetDateTime createdAt(MessageView message) {
    return message.createdAt().atOffset(ZoneOffset.UTC);
  }

  record PostMessageInput(String roomId, String text, @Nullable String clientMessageId) {}
}
