package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomResponse;
import io.github.g1thappens.chat.service.model.MessageView;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;

/** The feed of a room as an hRPC server stream, like a non-browser client with a header. */
final class HrpcStreamClient implements StreamClient {

  private final int port;
  private final @Nullable String accessToken;

  HrpcStreamClient(int port, @Nullable String accessToken) {
    this.port = port;
    this.accessToken = accessToken;
  }

  @Override
  public String name() {
    return "hRPC";
  }

  @Override
  public String transport() {
    return "hrpc";
  }

  @Override
  public StreamClient withAccessToken(@Nullable String accessToken) {
    return new HrpcStreamClient(port, accessToken);
  }

  @Override
  public Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq) {
    var request = SubscribeToRoomRequest.newBuilder().setRoomId(roomId.toString());
    if (afterSeq != null) {
      request.setAfterSeq(afterSeq);
    }
    return HrpcStreamCall.open(
            port, accessToken, "SubscribeToRoom", request.build(), SubscribeToRoomResponse.parser())
        .map(response -> ProtoViews.message(response.getMessage()));
  }
}
