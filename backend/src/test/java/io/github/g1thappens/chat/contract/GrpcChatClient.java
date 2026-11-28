package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.api.proto.v1.ChatResponse;
import io.github.g1thappens.chat.api.proto.v1.ChatStreamServiceGrpc;
import io.github.g1thappens.chat.service.model.MessageView;
import io.grpc.Channel;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;
import reactor.core.publisher.Flux;

/** The bidirectional gRPC chat, joining one room per call. */
final class GrpcChatClient implements StreamClient {

  private final Channel channel;
  private final ChatStreamServiceGrpc.ChatStreamServiceStub stub;

  GrpcChatClient(Channel channel, @Nullable String accessToken) {
    this.channel = channel;
    var stub = ChatStreamServiceGrpc.newStub(channel);
    this.stub =
        accessToken == null
            ? stub
            : stub.withInterceptors(new BearerTokenAuthenticationInterceptor(accessToken));
  }

  @Override
  public String name() {
    return "gRPC chat";
  }

  @Override
  public String transport() {
    return "grpc";
  }

  @Override
  public StreamClient withAccessToken(@Nullable String accessToken) {
    return new GrpcChatClient(channel, accessToken);
  }

  @Override
  public Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq) {
    var request = ProtoViews.joinRequest(roomId, afterSeq);
    return Flux.<ChatResponse>create(sink -> stub.chat(new GrpcResponses<>(sink)).onNext(request))
        .concatMap(ProtoViews::chatMessage);
  }
}
