package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.InvalidProtocolBufferException;
import io.github.g1thappens.chat.api.proto.hrpc.HrpcProto;
import io.github.g1thappens.chat.api.proto.v1.PostMessageRequest;
import io.netty.handler.codec.http.HttpHeaderNames;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

/** Size limits of each transport. They protect the server, so every protocol needs one. */
@IntegrationTest
class TransportLimitsIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final int port;
  private final RestClient http;

  TransportLimitsIT(@LocalServerPort int port) {
    this.port = port;
    this.http =
        RestClient.builder()
            .baseUrl("http://localhost:" + port + "/api/v1")
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
            .build();
  }

  @Test
  void rest_rejects_a_json_body_over_64_kb() {
    var body = "{\"displayName\":\"" + "a".repeat(64 * 1024) + "\"}";

    var response =
        http.post()
            .uri("/auth/register") // public, so the limit is reached without a token
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
            .toEntity(Problem.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(response.getBody()).isEqualTo(new Problem("resource_exhausted"));
  }

  @Test
  void websocket_closes_the_session_with_1009_on_a_text_message_over_16_kb() {
    var tooLarge = "x".repeat(16 * 1024 + 1);

    var status =
        HttpClient.create()
            .headers(headers -> headers.set(HttpHeaderNames.AUTHORIZATION, "Bearer " + login()))
            .websocket()
            .uri("ws://localhost:" + port + "/ws/v1/chat")
            .handle((inbound, outbound) ->
                outbound.sendString(Mono.just(tooLarge)).then().then(inbound.receiveCloseStatus()))
            .blockLast(TIMEOUT);

    assertThat(status).isNotNull();
    assertThat(status.code()).isEqualTo(1009);
  }

  @Test
  void hrpc_rejects_a_request_message_over_64_kb() throws InvalidProtocolBufferException {
    var tooLarge = PostMessageRequest.newBuilder().setText("x".repeat(64 * 1024)).build();

    var response =
        http.post()
            .uri(URI.create("http://localhost:" + port + "/chat.v1.ChatService/PostMessage"))
            .headers(headers -> headers.setBearerAuth(login()))
            .contentType(MediaType.parseMediaType("application/hrpc"))
            .body(tooLarge.toByteArray())
            .retrieve()
            .toEntity(byte[].class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(response.getBody()).isNotNull();
    var error = HrpcProto.Error.parseFrom(response.getBody());
    assertThat(error.getIdentifier()).isEqualTo("resource_exhausted");
  }

  @Test
  void graphql_rejects_a_request_over_64_kb() {
    var tooLarge = new GraphQlRequest("{ me { id } } # " + "x".repeat(64 * 1024));

    var response =
        http.post()
            .uri(URI.create("http://localhost:" + port + "/graphql"))
            .headers(headers -> headers.setBearerAuth(login()))
            .contentType(MediaType.APPLICATION_JSON)
            .body(tooLarge)
            .retrieve()
            .toEntity(Problem.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(response.getBody()).isEqualTo(new Problem("resource_exhausted"));
  }

  /** Signed bodies are read as raw bytes, which the JSON limit doesn't cover. */
  @Test
  void incoming_hook_rejects_a_body_over_64_kb() {
    var body = "{\"text\":\"" + "a".repeat(64 * 1024) + "\"}";

    var response =
        http.post()
            .uri("/incoming-hooks/{hookId}", UUID.randomUUID()) // checked before the hook
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
            .toEntity(Problem.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(response.getBody()).isEqualTo(new Problem("resource_exhausted"));
  }

  private String login() {
    return TestUser.register(port).accessToken();
  }

  record Problem(String code) {}

  record GraphQlRequest(String query) {}
}
