package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.api.proto.v1.ChatResponse;
import io.github.g1thappens.chat.service.model.MessageView;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;

/** The bidirectional hRPC chat, joining one room per connection. */
final class HrpcChatClient implements StreamClient {

  private final int port;
  private final @Nullable String accessToken;

  HrpcChatClient(int port, @Nullable String accessToken) {
    this.port = port;
    this.accessToken = accessToken;
  }

  @Override
  public String name() {
    return "hRPC chat";
  }

  @Override
  public String transport() {
    return "hrpc";
  }

  @Override
  public StreamClient withAccessToken(@Nullable String accessToken) {
    return new HrpcChatClient(port, accessToken);
  }

  @Override
  public Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq) {
    var request = ProtoViews.joinRequest(roomId, afterSeq);
    return HrpcStreamCall.open(port, accessToken, "Chat", request, ChatResponse.parser())
        .concatMap(ProtoViews::chatMessage);
  }
}
