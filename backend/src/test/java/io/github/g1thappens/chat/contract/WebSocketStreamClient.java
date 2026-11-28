package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.MessageView;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakeException;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The WebSocket chat, joining one room per connection, like a non-browser client. */
final class WebSocketStreamClient implements StreamClient {

  private static final JsonMapper JSON = JsonMapper.shared();

  private final int port;
  private final @Nullable String accessToken;

  WebSocketStreamClient(int port, @Nullable String accessToken) {
    this.port = port;
    this.accessToken = accessToken;
  }

  @Override
  public String name() {
    return "WebSocket";
  }

  @Override
  public String transport() {
    return "websocket";
  }

  @Override
  public StreamClient withAccessToken(@Nullable String accessToken) {
    return new WebSocketStreamClient(port, accessToken);
  }

  @Override
  public Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq) {
    var join = new Frame("room.join", "join-1", JSON.valueToTree(new Join(roomId, afterSeq)));
    return HttpClient.create()
        .headers(headers -> {
          if (accessToken != null) {
            headers.set(HttpHeaderNames.AUTHORIZATION, "Bearer " + accessToken);
          }
        })
        .websocket()
        .uri("ws://localhost:" + port + "/ws/v1/chat")
        .handle((inbound, outbound) ->
            outbound
                .sendString(Mono.just(JSON.writeValueAsString(join)))
                .then()
                .thenMany(inbound.aggregateFrames().receive().asString()))
        .concatMap(WebSocketStreamClient::message)
        .onErrorMap(WebSocketClientHandshakeException.class, ProtocolError::fromRejectedHandshake);
  }

  /** Messages pass, acks and typing signals are skipped, an error frame fails. */
  private static Mono<MessageView> message(String text) {
    var frame = JSON.readValue(text, Frame.class);
    return switch (frame.type()) {
      case "message.new" -> Mono.just(JSON.treeToValue(frame.payload(), MessageView.class));
      case "error" -> {
        var error = JSON.treeToValue(frame.payload(), ErrorPayload.class);
        var fields =
            error.errors() == null
                ? List.<String>of()
                : error.errors().stream().map(FieldViolation::field).toList();
        yield Mono.error(new ProtocolError(error.code(), null, fields, text));
      }
      default -> Mono.empty();
    };
  }

  record Frame(String type, @Nullable String requestId, JsonNode payload) {}

  record Join(UUID roomId, @Nullable Long afterSeq) {}

  record ErrorPayload(String code, String message, @Nullable List<FieldViolation> errors) {}
}
