package io.github.g1thappens.chat.api.request.grpc;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.proto.v1.ChatServiceGrpc;
import io.github.g1thappens.chat.api.proto.v1.CreateRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.GetMeRequest;
import io.github.g1thappens.chat.api.proto.v1.GetRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesResponse;
import io.github.g1thappens.chat.api.proto.v1.ListRoomsRequest;
import io.github.g1thappens.chat.api.proto.v1.ListRoomsResponse;
import io.github.g1thappens.chat.api.proto.v1.Message;
import io.github.g1thappens.chat.api.proto.v1.PostMessageRequest;
import io.github.g1thappens.chat.api.proto.v1.Room;
import io.github.g1thappens.chat.api.proto.v1.User;
import io.github.g1thappens.chat.api.rpc.ChatProtoHandler;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

/**
 * {@code chat.v1.ChatService} over gRPC. The calls themselves are in {@link ChatProtoHandler}; a
 * failure just leaves the method as an exception, which {@link GrpcErrorHandler} turns into a
 * status.
 */
@GrpcService
final class ChatGrpcService extends ChatServiceGrpc.ChatServiceImplBase {

  private final ChatProtoHandler handler;

  ChatGrpcService(ChatProtoHandler handler) {
    this.handler = handler;
  }

  @Override
  public void getMe(GetMeRequest request, StreamObserver<User> responseObserver) {
    respond(responseObserver, handler.getMe(CurrentUser.id()));
  }

  @Override
  public void listRooms(
      ListRoomsRequest request, StreamObserver<ListRoomsResponse> responseObserver) {
    respond(responseObserver, handler.listRooms(request));
  }

  @Override
  public void createRoom(CreateRoomRequest request, StreamObserver<Room> responseObserver) {
    respond(responseObserver, handler.createRoom(CurrentUser.id(), request));
  }

  @Override
  public void getRoom(GetRoomRequest request, StreamObserver<Room> responseObserver) {
    respond(responseObserver, handler.getRoom(request));
  }

  @Override
  public void listMessages(
      ListMessagesRequest request, StreamObserver<ListMessagesResponse> responseObserver) {
    respond(responseObserver, handler.listMessages(request));
  }

  @Override
  public void postMessage(PostMessageRequest request, StreamObserver<Message> responseObserver) {
    respond(responseObserver, handler.postMessage(CurrentUser.id(), request));
  }

  private static <T> void respond(StreamObserver<T> responseObserver, T response) {
    responseObserver.onNext(response);
    responseObserver.onCompleted();
  }
}
