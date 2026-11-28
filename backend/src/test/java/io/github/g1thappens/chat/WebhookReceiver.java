package io.github.g1thappens.chat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;

/**
 * A local HTTP server playing webhook receivers. Each endpoint gives scripted answers in order,
 * repeats the last one for any further request and records the requests it gets.
 */
final class WebhookReceiver implements AutoCloseable {

  private final HttpServer server;
  private final Map<String, Endpoint> endpoints = new ConcurrentHashMap<>();

  private WebhookReceiver(HttpServer server) {
    this.server = server;
  }

  static WebhookReceiver start() throws IOException {
    var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(
        Executors.newVirtualThreadPerTaskExecutor()); // so a slow answer blocks nobody else
    var receiver = new WebhookReceiver(server);
    server.createContext("/", receiver::handle);
    server.start();
    return receiver;
  }

  /** A new endpoint with these answers; its URL uses plain http and the loopback address. */
  String endpoint(Answer... answers) {
    var path = "/" + UUID.randomUUID();
    endpoints.put(path, new Endpoint(List.of(answers)));
    var address = server.getAddress();
    return "http://" + address.getHostString() + ":" + address.getPort() + path;
  }

  List<Request> requests(String url) {
    return List.copyOf(endpoint(URI.create(url).getPath()).requests);
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private void handle(HttpExchange exchange) throws IOException {
    try {
      var endpoint = endpoint(exchange.getRequestURI().getPath());
      var headers = new HttpHeaders();
      exchange.getRequestHeaders().forEach(headers::addAll);
      var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      endpoint.requests.add(new Request(headers, body));
      var answer = endpoint.next();
      sleep(answer.delay());
      exchange.sendResponseHeaders(answer.status(), -1);
    } finally {
      exchange.close();
    }
  }

  private Endpoint endpoint(String path) {
    return Objects.requireNonNull(endpoints.get(path), () -> "no endpoint " + path);
  }

  private static void sleep(Duration delay) {
    try {
      Thread.sleep(delay);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  /** A request as received; webhooks carry JSON, so the body is text. */
  record Request(HttpHeaders headers, String body) {

    @Nullable String header(String name) {
      return headers.getFirst(name);
    }
  }

  /** The status of an answer, sent after a delay. */
  record Answer(int status, Duration delay) {

    static Answer status(int status) {
      return new Answer(status, Duration.ZERO);
    }

    static Answer after(Duration delay, int status) {
      return new Answer(status, delay);
    }
  }

  private static final class Endpoint {

    private final List<Answer> answers;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger answered = new AtomicInteger();

    Endpoint(List<Answer> answers) {
      this.answers = List.copyOf(answers);
    }

    Answer next() {
      return answers.get(Math.min(answered.getAndIncrement(), answers.size() - 1));
    }
  }
}
