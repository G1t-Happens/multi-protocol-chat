package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.MessageView;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Server-sent events, read like a non-browser client that sends an Authorization header. */
final class SseStreamClient implements StreamClient {

  private static final ParameterizedTypeReference<ServerSentEvent<String>> EVENTS =
      new ParameterizedTypeReference<>() {};

  private final int port;
  private final @Nullable String accessToken;
  private final WebClient http;

  SseStreamClient(int port, @Nullable String accessToken) {
    this.port = port;
    this.accessToken = accessToken;
    this.http = WebClient.create("http://localhost:" + port + "/api/v1");
  }

  @Override
  public String name() {
    return "SSE";
  }

  @Override
  public String transport() {
    return "sse";
  }

  @Override
  public StreamClient withAccessToken(@Nullable String accessToken) {
    return new SseStreamClient(port, accessToken);
  }

  @Override
  public Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq) {
    return http.get()
        .uri("/rooms/{roomId}/stream", roomId)
        .accept(MediaType.TEXT_EVENT_STREAM)
        .headers(headers -> {
          if (accessToken != null) {
            headers.setBearerAuth(accessToken);
          }
          if (afterSeq != null) {
            headers.set("Last-Event-ID", afterSeq.toString());
          }
        })
        .retrieve()
        .onStatus(
            HttpStatusCode::isError,
            response -> response.bodyToMono(String.class).map(ProtocolError::fromProblemDetails))
        .bodyToFlux(EVENTS)
        .concatMap(SseStreamClient::message);
  }

  /** Messages pass, comments are skipped, and an error event ends the stream. */
  private static Mono<MessageView> message(ServerSentEvent<String> event) {
    var data = Objects.requireNonNullElse(event.data(), "");
    return switch (Objects.requireNonNullElse(event.event(), "")) {
      case "message.new" -> Mono.just(JsonMapper.shared().readValue(data, MessageView.class));
      case "error" -> {
        var error = JsonMapper.shared().readValue(data, StreamError.class);
        yield Mono.error(new ProtocolError(error.code(), null, List.of(), data));
      }
      default -> Mono.empty();
    };
  }

  record StreamError(String code) {}
}
