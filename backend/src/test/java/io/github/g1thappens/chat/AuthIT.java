package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.g1thappens.chat.api.CorsProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Login, tokens, stream tickets and transport security beyond the error contract. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class AuthIT {

  private static final JsonMapper JSON = JsonMapper.shared();

  private final int port;
  private final URI baseUri;
  private final RestClient http;
  private final CorsProperties cors;

  AuthIT(@LocalServerPort int port, CorsProperties cors) {
    this.port = port;
    this.cors = cors;
    this.baseUri = URI.create("http://localhost:" + port + "/api/v1/");
    this.http =
        RestClient.builder()
            .baseUrl(baseUri.toString())
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
            .build();
  }

  @Test
  void unknown_username_and_wrong_password_get_identical_answers() {
    var username = register(TestData.PASSWORD);

    var wrongPassword = login(username, "not the right password");
    var unknownUsername = login(TestData.username(), TestData.PASSWORD);

    assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(unknownUsername.getStatusCode()).isEqualTo(wrongPassword.getStatusCode());
    assertThat(unknownUsername.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE))
        .isEqualTo(wrongPassword.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE));
    assertThat(problemOf(unknownUsername)).isEqualTo(problemOf(wrongPassword));
  }

  @Test
  void passwords_stop_at_72_bytes_because_bcrypt_ignores_the_rest() {
    var tooLong = "ä".repeat(36) + "a"; // 37 characters but 73 bytes in UTF-8
    var longest = "a".repeat(72);
    var username = register(longest);

    assertThat(register(TestData.username(), tooLong).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(login(username, longest).getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(login(username, longest + "b").getStatusCode()) // bcrypt alone would accept it
        .isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void responses_set_no_cookie_and_carry_security_headers() {
    var username = register(TestData.PASSWORD);

    var headers = login(username, TestData.PASSWORD).getHeaders();

    assertThat(headers.containsHeader(HttpHeaders.SET_COOKIE)).isFalse();
    assertThat(headers.getCacheControl()).contains("no-store");
    assertThat(headers.getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(headers.getFirst("X-Frame-Options")).isEqualTo("DENY");
    assertThat(headers.getFirst("Content-Security-Policy")).isEqualTo("frame-ancestors 'none'");
  }

  /**
   * Browsers send their origin with every cross-origin request and WebSocket handshake. Only
   * origins in {@code chat.security.cors.allowed-origins} get through, on every endpoint.
   */
  @Test
  void browsers_get_through_from_allowed_origins_only() {
    var token = accessToken();
    var allowed = cors.allowedOrigins().getFirst();
    var foreign = "https://foreign.example";

    assertThat(preflight(allowed).getHeaders().getAccessControlAllowOrigin()).isEqualTo(allowed);
    assertThat(preflight(foreign).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    for (var origin : new String[] {allowed, foreign}) {
      var expected =
          (origin.equals(allowed) ? HttpStatus.SWITCHING_PROTOCOLS : HttpStatus.FORBIDDEN).value();
      assertThat(handshake("/ws/v1/chat", origin, token)).as("chat").isEqualTo(expected);
      assertThat(handshake("/graphql-ws", origin, token, "graphql-transport-ws"))
          .as("GraphQL")
          .isEqualTo(expected);
      assertThat(handshake("/chat.v1.ChatStreamService/SubscribeToRoom", origin, token, "hrpc1"))
          .as("hRPC")
          .isEqualTo(expected);
    }
  }

  @Test
  void stream_ticket_opens_exactly_one_stream_without_an_authorization_header() throws Exception {
    var username = register(TestData.PASSWORD);
    var token = JSON.readValue(login(username, TestData.PASSWORD).getBody(), Token.class);
    var room =
        http.post()
            .uri("/rooms")
            .headers(headers -> headers.setBearerAuth(token.accessToken()))
            .body(new NewRoom(TestData.roomName()))
            .retrieve()
            .body(Room.class);
    var ticket =
        http.post()
            .uri("/auth/stream-tickets")
            .headers(headers -> headers.setBearerAuth(token.accessToken()))
            .retrieve()
            .body(Ticket.class);
    assertThat(room).isNotNull();
    assertThat(ticket).isNotNull();

    assertThat(openStream(room.id(), ticket.ticket())).isEqualTo(HttpStatus.OK.value());
    assertThat(openStream(room.id(), ticket.ticket())).isEqualTo(HttpStatus.UNAUTHORIZED.value());
  }

  @Test
  void passwords_and_tokens_never_reach_the_logs(CapturedOutput output) {
    var password = "secret " + UUID.randomUUID();
    var username = register(password);
    var token = JSON.readValue(login(username, password).getBody(), Token.class).accessToken();
    login(TestData.username(), password);
    http.get()
        .uri("/users/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token + "tampered")
        .retrieve()
        .toBodilessEntity();

    assertThat(token).isNotBlank();
    assertThat(output.getAll()).doesNotContain(password).doesNotContain(token);
  }

  private String register(String password) {
    var username = TestData.username();
    assertThat(register(username, password).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    return username;
  }

  private ResponseEntity<String> register(String username, String password) {
    return http.post()
        .uri("/auth/register")
        .body(new Registration(username, "Auth tester", password))
        .retrieve()
        .toEntity(String.class);
  }

  private ResponseEntity<String> login(String username, String password) {
    return http.post()
        .uri("/auth/login")
        .body(new Login(username, password))
        .retrieve()
        .toEntity(String.class);
  }

  private String accessToken() {
    var username = register(TestData.PASSWORD);
    return JSON.readValue(login(username, TestData.PASSWORD).getBody(), Token.class).accessToken();
  }

  /** The CORS preflight of a browser that wants to create a room. */
  private ResponseEntity<Void> preflight(String origin) {
    return http.options()
        .uri("/rooms")
        .header(HttpHeaders.ORIGIN, origin)
        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
        .retrieve()
        .toBodilessEntity();
  }

  /** The status of a WebSocket handshake from the given origin: 101 if it succeeded. */
  private int handshake(String path, String origin, String accessToken, String... subprotocol) {
    try (var client = HttpClient.newHttpClient()) {
      var builder =
          client
              .newWebSocketBuilder()
              .header(HttpHeaders.ORIGIN, origin)
              .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
      if (subprotocol.length > 0) {
        builder.subprotocols(subprotocol[0]);
      }
      builder
          .buildAsync(URI.create("ws://localhost:" + port + path), new WebSocket.Listener() {})
          .orTimeout(5, TimeUnit.SECONDS)
          .join()
          .abort();
      return HttpStatus.SWITCHING_PROTOCOLS.value();
    } catch (CompletionException failure) {
      if (failure.getCause() instanceof WebSocketHandshakeException rejected) {
        return rejected.getResponse().statusCode();
      }
      throw failure;
    }
  }

  /** Opens a room stream and closes it as soon as the status has arrived. */
  private int openStream(UUID roomId, String ticket) throws IOException, InterruptedException {
    var request =
        HttpRequest.newBuilder(
                baseUri.resolve("rooms/%s/stream?ticket=%s".formatted(roomId, ticket)))
            .timeout(Duration.ofSeconds(5)) // until the status line, not for the endless body
            .build();
    try (var client = HttpClient.newHttpClient()) {
      var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
      response.body().close();
      return response.statusCode();
    }
  }

  /** Everything of a problem except the request ID, which differs per request anyway. */
  private static Problem problemOf(ResponseEntity<String> response) {
    return JSON.readValue(response.getBody(), Problem.class);
  }

  record Registration(String username, String displayName, String password) {}

  record Login(String username, String password) {}

  record Token(String accessToken) {}

  record NewRoom(String name) {}

  record Room(UUID id) {}

  record Ticket(String ticket) {}

  record Problem(
      String type, String title, int status, String detail, String instance, String code) {}
}
