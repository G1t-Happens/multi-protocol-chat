package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.api.proto.v1.ChatServiceGrpc;
import io.github.g1thappens.chat.api.proto.v1.CreateRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.GetRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesRequest;
import io.github.g1thappens.chat.api.proto.v1.PostMessageRequest;
import io.github.g1thappens.chat.api.proto.v1.Room;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.RoomView;
import io.grpc.Channel;
import io.grpc.StatusRuntimeException;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;

/** gRPC request/response calls with a blocking stub; errors arrive as statuses with details. */
final class GrpcRequestClient implements RequestClient {

  private final Channel channel;
  private final ChatServiceGrpc.ChatServiceBlockingStub stub;

  GrpcRequestClient(Channel channel, @Nullable String accessToken) {
    this.channel = channel;
    var stub = ChatServiceGrpc.newBlockingStub(channel);
    this.stub =
        accessToken == null
            ? stub
            : stub.withInterceptors(new BearerTokenAuthenticationInterceptor(accessToken));
  }

  @Override
  public String name() {
    return "gRPC";
  }

  @Override
  public RequestClient withAccessToken(@Nullable String accessToken) {
    return new GrpcRequestClient(channel, accessToken);
  }

  @Override
  public RoomView createRoom(String name) {
    var request = CreateRoomRequest.newBuilder().setRoom(Room.newBuilder().setName(name)).build();
    return ProtoViews.room(call(() -> stub.createRoom(request)));
  }

  @Override
  public RoomView getRoom(String roomId) {
    var request = GetRoomRequest.newBuilder().setRoomId(roomId).build();
    return ProtoViews.room(call(() -> stub.getRoom(request)));
  }

  @Override
  public MessageView postMessage(UUID roomId, String text, @Nullable String clientMessageId) {
    var request = PostMessageRequest.newBuilder().setRoomId(roomId.toString()).setText(text);
    if (clientMessageId != null) {
      request.setClientMessageId(clientMessageId);
    }
    return ProtoViews.message(call(() -> stub.postMessage(request.build())));
  }

  @Override
  public Page<MessageView> listMessages(UUID roomId, int limit, @Nullable String cursor) {
    var request = ListMessagesRequest.newBuilder().setRoomId(roomId.toString()).setPageSize(limit);
    if (cursor != null) {
      request.setPageToken(cursor);
    }
    var response = call(() -> stub.listMessages(request.build()));
    return new Page<>(
        response.getMessagesList().stream().map(ProtoViews::message).toList(),
        response.getNextPageToken().isEmpty() ? null : response.getNextPageToken());
  }

  private static <T> T call(Supplier<T> call) {
    try {
      return call.get();
    } catch (StatusRuntimeException exception) {
      throw ProtocolError.fromGrpcStatus(exception);
    }
  }
}
