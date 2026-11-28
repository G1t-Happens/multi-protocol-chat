package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.api.proto.v1.ChatStreamServiceGrpc;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomResponse;
import io.github.g1thappens.chat.service.model.MessageView;
import io.grpc.Channel;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;
import reactor.core.publisher.Flux;

/** The feed of a room as a gRPC server stream, read with an asynchronous stub. */
final class GrpcStreamClient implements StreamClient {

  private final Channel channel;
  private final ChatStreamServiceGrpc.ChatStreamServiceStub stub;

  GrpcStreamClient(Channel channel, @Nullable String accessToken) {
    this.channel = channel;
    var stub = ChatStreamServiceGrpc.newStub(channel);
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
  public String transport() {
    return "grpc";
  }

  @Override
  public StreamClient withAccessToken(@Nullable String accessToken) {
    return new GrpcStreamClient(channel, accessToken);
  }

  @Override
  public Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq) {
    var request = SubscribeToRoomRequest.newBuilder().setRoomId(roomId.toString());
    if (afterSeq != null) {
      request.setAfterSeq(afterSeq);
    }
    return Flux.<SubscribeToRoomResponse>create(
            sink -> stub.subscribeToRoom(request.build(), new GrpcResponses<>(sink)))
        .map(response -> ProtoViews.message(response.getMessage()));
  }
}
