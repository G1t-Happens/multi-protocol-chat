package io.github.g1thappens.chat.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.g1thappens.chat.service.WebhookHttpClient.Response;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The webhook client's protection against server-side request forgery, with the production
 * settings: no request reaches an address that isn't public, and no redirect is followed. A local
 * receiver shows that each request would arrive otherwise.
 */
class WebhookSsrfTest {

  private static final WebhookProperties PRODUCTION = properties(false);

  private final List<String> received = new CopyOnWriteArrayList<>();
  private HttpServer receiver;

  @BeforeEach
  void startReceiver() throws IOException {
    receiver = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    receiver.createContext(
        "/",
        exchange -> {
          received.add(exchange.getRequestURI().getPath());
          if (exchange.getRequestURI().getPath().equals("/moved")) {
            exchange.getResponseHeaders().add("Location", "/hook");
            exchange.sendResponseHeaders(307, -1);
          } else {
            exchange.sendResponseHeaders(204, -1);
          }
          exchange.close();
        });
    receiver.start();
  }

  @AfterEach
  void stopReceiver() {
    receiver.stop(0);
  }

  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1", "10.0.0.1", "169.254.169.254"})
  void blocks_addresses_that_are_not_public(String address) {
    var response = post(new WebhookHttpClient(PRODUCTION), url(address, "/hook"));

    assertThat(response).isInstanceOf(Response.Refused.class);
    assertThat(received).isEmpty();
  }

  @Test
  void reaches_the_local_receiver_only_with_private_addresses_allowed() {
    var response = post(new WebhookHttpClient(properties(true)), url("127.0.0.1", "/hook"));

    assertThat(response).isEqualTo(new Response.Answered(204));
    assertThat(received).containsExactly("/hook");
  }

  @Test
  void does_not_follow_a_redirect() {
    var response = post(new WebhookHttpClient(properties(true)), url("127.0.0.1", "/moved"));

    assertThat(response).isEqualTo(new Response.Answered(307));
    assertThat(received).containsExactly("/moved");
  }

  private URI url(String address, String path) {
    return URI.create("http://%s:%d%s".formatted(address, receiver.getAddress().getPort(), path));
  }

  private static Response post(WebhookHttpClient client, URI url) {
    return client.post(
        url, "application/json", "msg_1", 1614265330, "v1,c2ln", new byte[] {'{', '}'});
  }

  /** Production defaults, apart from the addresses. */
  private static WebhookProperties properties(boolean allowPrivateAddresses) {
    return new WebhookProperties(
        Duration.ofSeconds(3),
        Duration.ofSeconds(5),
        6,
        Duration.ofSeconds(2),
        Duration.ofSeconds(30),
        5,
        4,
        Duration.ofMinutes(5),
        false,
        allowPrivateAddresses);
  }
}
