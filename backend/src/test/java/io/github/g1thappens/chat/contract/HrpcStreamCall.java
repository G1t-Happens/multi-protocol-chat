package io.github.g1thappens.chat.contract;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.Parser;
import io.github.g1thappens.chat.api.proto.hrpc.HrpcProto;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakeException;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.WebsocketClientSpec;

/**
 * A streaming hRPC call over a WebSocket, written strictly after the specification: the handshake
 * offers the subprotocol {@code hrpc1}, requests go as binary messages, and each binary message of
 * the server starts with an opcode, {@code 0} before a response and {@code 1} before an error.
 *
 * <p>Netty refuses a handshake whose answer doesn't select the offered subprotocol, which is the
 * version check the specification asks of clients.
 */
final class HrpcStreamCall {

  private HrpcStreamCall() {}

  /**
   * Calls a streaming RPC of {@code chat.v1.ChatStreamService} with its first request. Cancelling
   * the responses closes the connection.
   */
  static <T> Flux<T> open(
      int port, @Nullable String accessToken, String rpc, Message request, Parser<T> parser) {
    return HttpClient.create()
        .headers(headers -> {
          if (accessToken != null) {
            headers.set(HttpHeaderNames.AUTHORIZATION, "Bearer " + accessToken);
          }
        })
        .websocket(WebsocketClientSpec.builder().protocols("hrpc1").build())
        .uri("ws://localhost:" + port + "/chat.v1.ChatStreamService/" + rpc)
        .handle((inbound, outbound) ->
            outbound
                .sendByteArray(Mono.just(request.toByteArray()))
                .then()
                .thenMany(inbound.aggregateFrames().receive().asByteArray()))
        .concatMap(frame -> decode(frame, parser))
        .onErrorMap(WebSocketClientHandshakeException.class, ProtocolError::fromRejectedHandshake);
  }

  private static <T> Mono<T> decode(byte[] frame, Parser<T> parser) {
    try {
      return switch (frame[0]) {
        case 0 -> Mono.just(parser.parseFrom(frame, 1, frame.length - 1));
        case 1 -> {
          var error = HrpcProto.Error.parser().parseFrom(frame, 1, frame.length - 1);
          yield Mono.error(ProtocolError.fromHrpcError(error));
        }
        default -> Mono.error(new AssertionError("Unknown opcode " + frame[0]));
      };
    } catch (InvalidProtocolBufferException malformed) {
      return Mono.error(malformed);
    }
  }
}
