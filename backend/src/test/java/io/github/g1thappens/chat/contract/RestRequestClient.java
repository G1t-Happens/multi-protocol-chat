package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.RoomView;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

/** REST with JSON over HTTP; errors arrive as problem details. */
final class RestRequestClient implements RequestClient {

  private final int port;
  private final RestClient http;

  RestRequestClient(int port, @Nullable String accessToken) {
    this.port = port;
    this.http =
        RestClient.builder()
            .baseUrl("http://localhost:" + port + "/api/v1")
            .defaultHeaders(headers -> {
              if (accessToken != null) {
                headers.setBearerAuth(accessToken);
              }
            })
            .defaultStatusHandler(
                HttpStatusCode::isError,
                (request, response) -> {
                  throw toProtocolError(response);
                })
            .build();
  }

  @Override
  public String name() {
    return "REST";
  }

  @Override
  public RequestClient withAccessToken(@Nullable String accessToken) {
    return new RestRequestClient(port, accessToken);
  }

  @Override
  public RoomView createRoom(String name) {
    return present(
        http.post().uri("/rooms").body(new CreateRoomBody(name)).retrieve().body(RoomView.class));
  }

  @Override
  public RoomView getRoom(String roomId) {
    return present(http.get().uri("/rooms/{roomId}", roomId).retrieve().body(RoomView.class));
  }

  @Override
  public MessageView postMessage(UUID roomId, String text, @Nullable String clientMessageId) {
    return present(
        http.post()
            .uri("/rooms/{roomId}/messages", roomId)
            .body(new PostMessageBody(text, clientMessageId))
            .retrieve()
            .body(MessageView.class));
  }

  @Override
  public Page<MessageView> listMessages(UUID roomId, int limit, @Nullable String cursor) {
    return present(
        http.get()
            .uri(uri ->
                uri.path("/rooms/{roomId}/messages")
                    .queryParam("limit", limit)
                    .queryParamIfPresent("cursor", Optional.ofNullable(cursor))
                    .build(roomId))
            .retrieve()
            .body(new ParameterizedTypeReference<Page<MessageView>>() {}));
  }

  /** A successful answer always has a body, every error answer throws before. */
  private static <T> T present(@Nullable T body) {
    return Objects.requireNonNull(body, "the response has no body");
  }

  private static ProtocolError toProtocolError(ClientHttpResponse response) throws IOException {
    var body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
    return ProtocolError.fromProblemDetails(body);
  }

  record CreateRoomBody(String name) {}

  record PostMessageBody(String text, @Nullable String clientMessageId) {}
}
