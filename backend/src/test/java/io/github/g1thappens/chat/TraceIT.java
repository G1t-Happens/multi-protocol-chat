package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

/**
 * The trace view of the playground: a message that a client sends within its own trace can be
 * followed through the server, to every open stream and through RabbitMQ to both consumers.
 */
@IntegrationTest
class TraceIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private static final ParameterizedTypeReference<ServerSentEvent<String>> EVENTS =
      new ParameterizedTypeReference<>() {};

  private final TestUser user;
  private final WebClient streams;

  TraceIT(@LocalServerPort int port) {
    this.user = TestUser.register(port);
    this.streams = WebClient.create("http://localhost:" + port);
  }

  @Test
  void a_message_is_one_trace_from_the_request_to_each_stream_and_consumer() {
    var roomId = createRoom();
    var traceId = hex(16);
    var clientSpanId = hex(8);

    // the first message proves that the subscription is live, so the second isn't replayed
    StepVerifier.create(messages(roomId))
        .then(() -> post(roomId, "Warm-up", null))
        .expectNext("Warm-up")
        .then(() -> post(roomId, "Traced", "00-%s-%s-01".formatted(traceId, clientSpanId)))
        .expectNext("Traced")
        .thenCancel()
        .verify(TIMEOUT);

    // the spans end on different threads, some after the response
    await()
        .atMost(TIMEOUT)
        .untilAsserted(() -> {
          var spans = trace(traceId);
          var request = only(spans, "server");
          assertThat(request.parentSpanId()).isEqualTo(clientSpanId);
          assertThat(request.name()).isEqualTo("http post /api/v1/rooms/{roomId}/messages");
          var delivery = spans.stream().filter(span -> span.name().equals("room deliver")).toList();
          assertThat(delivery)
              .singleElement()
              .extracting(Span::attributes)
              .isEqualTo(Map.of("chat.transport", "sse", "chat.seq", "2", "chat.messages", "1"));
          assertThat(only(spans, "producer").attributes())
              .containsEntry("messaging.destination.name", "chat.events");
          assertThat(spans)
              .filteredOn(span -> span.kind().equals("consumer"))
              .extracting(span -> span.attributes().get("messaging.destination.name"))
              .containsExactlyInAnyOrder("chat.stats", "chat.webhooks");
        });
  }

  @Test
  void a_trace_id_that_is_not_32_hex_digits_is_invalid() {
    var response =
        user.api().get().uri("/dev/traces/{traceId}", "abc").retrieve().toEntity(Problem.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody()).extracting(Problem::code).isEqualTo("invalid_argument");
  }

  /** The texts of the messages that the room's SSE stream delivers. */
  private Flux<String> messages(UUID roomId) {
    return streams
        .get()
        .uri("/api/v1/rooms/{roomId}/stream", roomId)
        .accept(MediaType.TEXT_EVENT_STREAM)
        .headers(headers -> headers.setBearerAuth(user.accessToken()))
        .retrieve()
        .bodyToFlux(EVENTS)
        .filter(event -> "message.new".equals(event.event()))
        .map(event ->
            JsonMapper.shared()
                .readValue(Objects.requireNonNull(event.data()), Message.class)
                .text());
  }

  private UUID createRoom() {
    var room =
        user.api()
            .post()
            .uri("/api/v1/rooms")
            .body(Map.of("name", TestData.roomName()))
            .retrieve()
            .body(Room.class);
    return Objects.requireNonNull(room).id();
  }

  private void post(UUID roomId, String text, @Nullable String traceparent) {
    var status =
        user.api()
            .post()
            .uri("/api/v1/rooms/{roomId}/messages", roomId)
            .headers(headers -> {
              if (traceparent != null) {
                headers.set("traceparent", traceparent);
              }
            })
            .body(Map.of("text", text))
            .retrieve()
            .toBodilessEntity()
            .getStatusCode();
    assertThat(status).isEqualTo(HttpStatus.CREATED);
  }

  private List<Span> trace(String traceId) {
    var trace = user.api().get().uri("/dev/traces/{traceId}", traceId).retrieve().body(Trace.class);
    assertThat(trace).isNotNull();
    return trace.spans();
  }

  /** The one span of a kind; the assertion fails while there is none or more than one. */
  private static Span only(List<Span> spans, String kind) {
    var matching = spans.stream().filter(span -> span.kind().equals(kind)).toList();
    assertThat(matching).hasSize(1);
    return matching.getFirst();
  }

  private static String hex(int bytes) {
    var random = new byte[bytes];
    ThreadLocalRandom.current().nextBytes(random);
    return HexFormat.of().formatHex(random);
  }

  private record Room(UUID id) {}

  private record Message(String text) {}

  private record Trace(List<Span> spans) {}

  private record Span(
      String spanId,
      @Nullable String parentSpanId,
      String name,
      String kind,
      Map<String, String> attributes) {}

  private record Problem(String code) {}
}
