package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

/**
 * A registered and logged-in user with its access token and a REST client that sends it. The client
 * doesn't throw on error responses, so tests can check status and body.
 */
public record TestUser(UUID id, String accessToken, RestClient api) {

  public static TestUser register(int port) {
    var http = RestClient.create("http://localhost:" + port);
    var username = TestData.username();
    var user =
        http.post()
            .uri("/api/v1/auth/register")
            .body(new Registration(username, "Test user", TestData.PASSWORD))
            .retrieve()
            .body(User.class);
    var token =
        http.post()
            .uri("/api/v1/auth/login")
            .body(new Login(username, TestData.PASSWORD))
            .retrieve()
            .body(Token.class);
    assertThat(user).isNotNull();
    assertThat(token).isNotNull();
    var api =
        RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .defaultHeaders(headers -> headers.setBearerAuth(token.accessToken()))
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
            .build();
    return new TestUser(user.id(), token.accessToken(), api);
  }

  @Override
  public String toString() {
    return "TestUser[id=%s, accessToken=***]".formatted(id);
  }

  private record Registration(String username, String displayName, String password) {}

  private record Login(String username, String password) {}

  private record User(UUID id) {}

  private record Token(String accessToken) {}
}
