package io.github.g1thappens.chat.api.rpc;

import io.github.g1thappens.chat.api.Ids;
import io.github.g1thappens.chat.api.proto.v1.CreateRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.GetRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesResponse;
import io.github.g1thappens.chat.api.proto.v1.ListRoomsRequest;
import io.github.g1thappens.chat.api.proto.v1.ListRoomsResponse;
import io.github.g1thappens.chat.api.proto.v1.Message;
import io.github.g1thappens.chat.api.proto.v1.PostMessageRequest;
import io.github.g1thappens.chat.api.proto.v1.Room;
import io.github.g1thappens.chat.api.proto.v1.User;
import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomService;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.CreateRoom;
import io.github.g1thappens.chat.service.model.PostMessage;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The request/response calls of {@code chat.v1.ChatService}, regardless of the transport: each
 * method takes the request message and returns the response. Failures leave as service layer
 * exceptions, which every transport maps in its own way.
 */
@Component
public final class ChatProtoHandler {

  private final UserService users;
  private final RoomService rooms;
  private final MessageService messages;

  public ChatProtoHandler(UserService users, RoomService rooms, MessageService messages) {
    this.users = users;
    this.rooms = rooms;
    this.messages = messages;
  }

  public User getMe(UUID userId) {
    return ProtoMapper.user(users.get(userId));
  }

  public ListRoomsResponse listRooms(ListRoomsRequest request) {
    var page = rooms.list(ProtoMapper.page(request.getPageSize(), request.getPageToken()));
    return ListRoomsResponse.newBuilder()
        .addAllRooms(page.items().stream().map(ProtoMapper::room).toList())
        .setNextPageToken(ProtoMapper.emptyIfNull(page.nextCursor()))
        .build();
  }

  public Room createRoom(UUID userId, CreateRoomRequest request) {
    return ProtoMapper.room(rooms.create(userId, new CreateRoom(request.getRoom().getName())));
  }

  public Room getRoom(GetRoomRequest request) {
    return ProtoMapper.room(rooms.get(Ids.parse("roomId", request.getRoomId())));
  }

  public ListMessagesResponse listMessages(ListMessagesRequest request) {
    var roomId = Ids.parse("roomId", request.getRoomId());
    var page =
        messages.list(roomId, ProtoMapper.page(request.getPageSize(), request.getPageToken()));
    return ListMessagesResponse.newBuilder()
        .addAllMessages(page.items().stream().map(ProtoMapper::message).toList())
        .setNextPageToken(ProtoMapper.emptyIfNull(page.nextCursor()))
        .build();
  }

  public Message postMessage(UUID userId, PostMessageRequest request) {
    var command =
        new PostMessage(
            Ids.parse("roomId", request.getRoomId()),
            request.getText(),
            ProtoMapper.nullIfEmpty(request.getClientMessageId()));
    return ProtoMapper.message(messages.post(userId, command));
  }
}
