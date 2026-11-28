package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.MessageView;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.client.GraphQlTransportException;
import org.springframework.graphql.client.SubscriptionErrorException;
import org.springframework.graphql.client.WebSocketGraphQlClient;
import org.springframework.graphql.client.WebSocketGraphQlClientInterceptor;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The GraphQL subscription over WebSocket with the graphql-ws protocol, like a browser: the
 * handshake carries no credentials, the access token comes in {@code connection_init}.
 */
final class GraphQlStreamClient implements StreamClient {

  private static final String SUBSCRIPTION =
      """
      subscription($roomId: ID!, $afterSeq: Long) {
        messageAdded(roomId: $roomId, afterSeq: $afterSeq) { %s }
      }
      """
          .formatted(GraphQlViews.MESSAGE_FIELDS);

  /** graphql-ws close code for a connection the server doesn't authenticate. */
  private static final int UNAUTHORIZED = 4401;

  private final int port;
  private final @Nullable String accessToken;

  GraphQlStreamClient(int port, @Nullable String accessToken) {
    this.port = port;
    this.accessToken = accessToken;
  }

  @Override
  public String name() {
    return "GraphQL subscription";
  }

  @Override
  public String transport() {
    return "graphql";
  }

  @Override
  public StreamClient withAccessToken(@Nullable String accessToken) {
    return new GraphQlStreamClient(port, accessToken);
  }

  /** Each subscription has a connection of its own, which closes when the subscription ends. */
  @Override
  public Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq) {
    return Flux.usingWhen(
            Mono.fromSupplier(this::connection),
            connection ->
                connection
                    .document(SUBSCRIPTION)
                    .variable("roomId", roomId)
                    .variable("afterSeq", afterSeq)
                    .retrieveSubscription("messageAdded")
                    .toEntity(GraphQlViews.Message.class),
            WebSocketGraphQlClient::stop)
        .map(GraphQlViews.Message::view)
        .onErrorMap(
            SubscriptionErrorException.class,
            failed -> ProtocolError.fromGraphQlErrors(failed.getErrors()))
        .onErrorMap(GraphQlTransportException.class, GraphQlStreamClient::disconnected);
  }

  private WebSocketGraphQlClient connection() {
    var credentials =
        new WebSocketGraphQlClientInterceptor() {
          @Override
          public Mono<Object> connectionInitPayload() {
            return Mono.justOrEmpty(accessToken)
                .map(token -> Map.of("Authorization", "Bearer " + token));
          }
        };
    return WebSocketGraphQlClient.builder(
            "ws://localhost:" + port + "/graphql-ws", new ReactorNettyWebSocketClient())
        .interceptor(credentials)
        .build();
  }

  /**
   * The connection is gone and only the close code tells why. The server refuses a connection in
   * reply to {@code connection_init}, and Spring's client reports a close before {@code
   * connection_ack} with the close status only in the message.
   */
  private static Throwable disconnected(GraphQlTransportException failure) {
    var refused =
        String.valueOf(failure.getMessage()).contains("CloseStatus[code=" + UNAUTHORIZED + ",");
    return new ProtocolError(
        refused ? "unauthenticated" : "internal",
        null,
        List.of(),
        String.valueOf(failure.getMessage()));
  }
}
