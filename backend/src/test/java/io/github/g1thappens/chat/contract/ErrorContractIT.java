package io.github.g1thappens.chat.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.g1thappens.chat.IntegrationTest;
import io.github.g1thappens.chat.TestData;
import io.github.g1thappens.chat.TestUser;
import io.github.g1thappens.chat.api.proto.hrpc.HrpcProto;
import io.github.g1thappens.chat.service.JwtProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import javax.crypto.spec.SecretKeySpec;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Every request protocol reports failures with the same error code, a request ID and no internal
 * details like exception names or SQL, and every stream protocol refuses a handshake without a
 * valid access token.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ErrorContractIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  /** Signs like the application, but with a key the application doesn't know. */
  private static final JwtEncoder FOREIGN_SIGNER =
      NimbusJwtEncoder.withSecretKey(
              new SecretKeySpec(
                  "a key of at least 32 bytes that nobody trusts".getBytes(StandardCharsets.UTF_8),
                  "HmacSHA256"))
          .algorithm(MacAlgorithm.HS256)
          .build();

  private final int port;
  private final ContractFixture fixture;
  private final JwtEncoder jwtEncoder;
  private final JwtProperties jwt;
  private final Clock clock;

  ErrorContractIT(
      @LocalServerPort int port,
      GrpcChannelFactory grpcChannels,
      JwtEncoder jwtEncoder,
      JwtProperties jwt,
      Clock clock) {
    this.port = port;
    this.fixture = ContractFixture.create(port, grpcChannels);
    this.jwtEncoder = jwtEncoder;
    this.jwt = jwt;
    this.clock = clock;
  }

  Stream<Named<RequestClient>> requestClients() {
    return fixture.namedRequestClients();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("requestClients")
  void unknown_room_is_not_found(RequestClient client) {
    var unknownRoomId = UUID.randomUUID();

    assertFails(() -> client.getRoom(unknownRoomId.toString()), "not_found");
    assertFails(() -> client.postMessage(unknownRoomId, "Hello?", null), "not_found");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("requestClients")
  void taken_room_name_and_reused_client_message_id_conflict(RequestClient client) {
    var room = client.createRoom(TestData.roomName());
    client.postMessage(room.id(), "First text", "c-1");

    assertFails(() -> client.createRoom(room.name()), "conflict");
    assertFails(() -> client.postMessage(room.id(), "Second text", "c-1"), "conflict");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("requestClients")
  void invalid_input_names_the_offending_field(RequestClient client) {
    var room = client.createRoom(TestData.roomName());

    assertInvalid(() -> client.postMessage(room.id(), "x".repeat(4001), null));
    // texts that PostgreSQL can't store, or takes for blank although String.isBlank() doesn't
    assertInvalid(() -> client.postMessage(room.id(), "a\u0000b", null));
    assertInvalid(() -> client.postMessage(room.id(), "\u0085", null));
    assertInvalid(() -> client.listMessages(room.id(), -1, null));
    assertInvalid(() -> client.listMessages(room.id(), 10, "not-a-cursor"));
    assertInvalid(() -> client.getRoom("not-a-uuid"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("requestClients")
  void calls_without_a_valid_access_token_are_unauthenticated(RequestClient client) {
    var now = clock.instant();
    var expired = token(jwtEncoder, now.minus(Duration.ofHours(1)), jwt.issuer(), jwt.audience());
    var fromAnotherIssuer = token(jwtEncoder, now, "another-issuer", jwt.audience());
    var forAnotherAudience = token(jwtEncoder, now, jwt.issuer(), "another-api");
    var signedWithAnotherKey = token(FOREIGN_SIGNER, now, jwt.issuer(), jwt.audience());

    for (var token :
        new @Nullable String[] {
          null, expired, fromAnotherIssuer, forAnotherAudience, signedWithAnotherKey
        }) {
      assertFails(
          () -> client.withAccessToken(token).createRoom(TestData.roomName()), "unauthenticated");
    }
  }

  /** Only REST manages webhooks, so this is the one failure that no other protocol reaches. */
  @Test
  void only_the_creator_of_a_room_manages_its_webhooks() {
    var room = fixture.requestClients().getFirst().createRoom(TestData.roomName());
    var stranger = TestUser.register(port);

    assertFails(
        () ->
            stranger
                .api()
                .post()
                .uri("/api/v1/rooms/{roomId}/webhooks", room.id())
                .body(Map.of("url", "https://example.com/hook"))
                .exchange((request, response) -> {
                  var body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
                  if (response.getStatusCode().isError()) {
                    throw ProtocolError.fromProblemDetails(body);
                  }
                  throw new AssertionError("Registered for a stranger: " + body);
                }),
        "forbidden");
  }

  /**
   * The Spring Security firewall rejects a path with a semicolon before any controller runs, and
   * the servlet container answers on its error page, still in the error format of the API.
   */
  @Test
  void a_path_that_the_firewall_rejects_is_answered_in_the_format_of_its_api() throws Exception {
    var rest = send(HttpRequest.newBuilder(uri("/api/v1/rooms;x=1")));
    var hrpc =
        send(
            HttpRequest.newBuilder(uri("/chat.v1.ChatService/GetMe;x=1"))
                .header("Content-Type", "application/hrpc")
                .POST(HttpRequest.BodyPublishers.noBody()));

    assertThat(rest.statusCode()).isEqualTo(400);
    assertThat(rest.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    assertThat(
            ProtocolError.fromProblemDetails(new String(rest.body(), StandardCharsets.UTF_8))
                .code())
        .isEqualTo("invalid_argument");
    assertThat(hrpc.statusCode()).isEqualTo(400);
    assertThat(hrpc.headers().firstValue("Content-Type")).hasValue("application/hrpc");
    assertThat(hrpc.headers().firstValue("Hrpc-Version")).hasValue("1");
    assertThat(ProtocolError.fromHrpcError(HrpcProto.Error.parseFrom(hrpc.body())).code())
        .isEqualTo("invalid_argument");
  }

  Stream<Named<StreamClient>> streamClients() {
    return fixture.namedStreamClients();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("streamClients")
  void stream_handshake_without_a_valid_access_token_is_rejected(StreamClient client) {
    var room = fixture.requestClients().getFirst().createRoom(TestData.roomName());
    var expired =
        token(jwtEncoder, clock.instant().minus(Duration.ofHours(1)), jwt.issuer(), jwt.audience());

    for (var token : new @Nullable String[] {null, expired}) {
      var thrown =
          catchThrowable(
              () -> client.withAccessToken(token).subscribe(room.id(), null).blockFirst(TIMEOUT));
      assertThat(thrown)
          .isInstanceOfSatisfying(
              ProtocolError.class, error -> assertThat(error.code()).isEqualTo("unauthenticated"));
    }
  }

  /** A token for the fixture user; only the given signer or claims can make it invalid. */
  private String token(JwtEncoder signer, Instant issuedAt, String issuer, String audience) {
    var claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .audience(List.of(audience))
            .subject(fixture.userId().toString())
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plus(jwt.ttl()))
            .build();
    return signer.encode(JwtEncoderParameters.from(claims)).getTokenValue();
  }

  /** The URI of a path as it is, the JDK client sends it without normalizing. */
  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private static HttpResponse<byte[]> send(HttpRequest.Builder request)
      throws IOException, InterruptedException {
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }
  }

  private static ProtocolError assertFails(ThrowingCallable call, String code) {
    var thrown = catchThrowable(call);
    assertThat(thrown).isInstanceOf(ProtocolError.class);
    var error = (ProtocolError) thrown;
    assertThat(error.code()).isEqualTo(code);
    assertThat(error.requestId()).as("requestId").matches("[0-9a-f]{32}");
    assertThat(error.response())
        .as("no internal details")
        .doesNotContainIgnoringCase("exception")
        .doesNotContain("org.", "java.", "_key", "insert");
    return error;
  }

  private static void assertInvalid(ThrowingCallable call) {
    assertThat(assertFails(call, "invalid_argument").fields()).isNotEmpty();
  }
}
