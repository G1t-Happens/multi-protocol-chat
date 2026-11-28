package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Posting through an incoming hook, authenticated by a Standard Webhooks signature instead of an
 * access token: a valid one stores the message in the name of the hook's creator, a wrong or old
 * one is refused, and a repeated request stores nothing twice.
 */
@IntegrationTest
class IncomingHookIT {

  private final TestUser user;
  private final RestClient sender;
  private final UUID roomId;
  private final Hook hook;

  IncomingHookIT(@LocalServerPort int port) {
    this.user = TestUser.register(port);
    this.sender =
        RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
            .build();
    var room =
        user.api()
            .post()
            .uri("/api/v1/rooms")
            .body(Map.of("name", TestData.roomName()))
            .retrieve()
            .body(Created.class);
    this.roomId = Objects.requireNonNull(room).id();
    this.hook =
        Objects.requireNonNull(
            user.api()
                .post()
                .uri("/api/v1/rooms/{roomId}/incoming-hooks", roomId)
                .retrieve()
                .body(Hook.class));
  }

  @Test
  void signed_message_appears_in_the_name_of_the_creator() {
    var response = send("msg_1", Instant.now(), "{\"text\": \"Beep boop\"}", this::sign);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(messages()).containsExactly(new Message(user.id(), "Beep boop", "msg_1"));
  }

  @Test
  void wrong_signature_is_refused_with_a_challenge() {
    var response =
        send("msg_2", Instant.now(), "{\"text\": \"Forged\"}", (id, time, body) -> "v1,Zm9yZ2Vk");

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isNotBlank();
    assertThat(response.getBody()).contains("\"code\":\"unauthenticated\"");
    assertThat(messages()).isEmpty();
  }

  @Test
  void signature_older_than_five_minutes_is_refused() {
    var sixMinutesAgo = Instant.now().minus(Duration.ofMinutes(6));

    var response = send("msg_3", sixMinutesAgo, "{\"text\": \"Too late\"}", this::sign);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void repeated_request_stores_the_message_once() {
    var now = Instant.now();

    var first = send("msg_4", now, "{\"text\": \"Once\"}", this::sign);
    var repeated = send("msg_4", now, "{\"text\": \"Once\"}", this::sign);

    assertThat(first.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(repeated.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(messages()).hasSize(1);
  }

  @Test
  void one_valid_signature_among_several_suffices() {
    var response =
        send(
            "msg_5",
            Instant.now(),
            "{\"text\": \"Rotated\"}",
            (id, time, body) -> "v1,b2xkIHNlY3JldA== " + sign(id, time, body));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
  }

  /** Sends without an access token, like an external sender: the signature authenticates. */
  private ResponseEntity<String> send(String id, Instant time, String body, Signer signer) {
    var timestamp = time.getEpochSecond();
    return sender
        .post()
        .uri(hook.url())
        .contentType(MediaType.APPLICATION_JSON)
        .header("webhook-id", id)
        .header("webhook-timestamp", Long.toString(timestamp))
        .header("webhook-signature", signer.sign(id, timestamp, body))
        .body(body.getBytes(StandardCharsets.UTF_8))
        .retrieve()
        .toEntity(String.class);
  }

  private String sign(String id, long timestamp, String body) {
    return StandardWebhooks.sign(hook.secret(), id, timestamp, body);
  }

  private List<Message> messages() {
    var page =
        user.api().get().uri("/api/v1/rooms/{roomId}/messages", roomId).retrieve().body(Page.class);
    return Objects.requireNonNull(page).items();
  }

  @FunctionalInterface
  interface Signer {
    String sign(String id, long timestamp, String body);
  }

  record Created(UUID id) {}

  record Hook(String url, String secret) {}

  record Page(List<Message> items) {}

  record Message(UUID authorId, String text, @Nullable String clientMessageId) {}
}
