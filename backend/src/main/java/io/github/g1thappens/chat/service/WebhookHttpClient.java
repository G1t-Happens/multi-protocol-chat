package io.github.g1thappens.chat.service;

import java.net.ConnectException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.FilteredHostException;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.boot.http.client.InetAddressFilter;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Posts webhooks. It's a client of its own, so its protections only apply to webhooks:
 *
 * <ul>
 *   <li>Server-side request forgery: a receiver must have a public address. The address its host
 *       resolves to is checked before connecting, and redirects are never followed, so a receiver
 *       can't send the request elsewhere.
 *   <li>Short timeouts, since a slow receiver keeps a listener thread waiting. Only the status of
 *       an answer is read, never its body.
 *   <li>No observation: the host of every receiver would become a tag of the HTTP client metrics,
 *       and trace headers would leak to third parties. {@code chat.webhooks.deliveries} counts the
 *       outcomes instead.
 * </ul>
 */
@Component
class WebhookHttpClient {

  /** The longest error description that a delivery keeps. */
  static final int MAX_ERROR_LENGTH = 200;

  private final RestClient http;

  WebhookHttpClient(WebhookProperties properties) {
    var addresses =
        properties.allowPrivateAddresses()
            ? InetAddressFilter.all()
            : InetAddressFilter.externalAddresses();
    var settings =
        HttpClientSettings.defaults()
            .withTimeouts(properties.connectTimeout(), properties.readTimeout())
            .withRedirects(HttpRedirects.DONT_FOLLOW)
            .withInetAddressFilter(addresses);
    // JDK client on purpose, the tests have other clients on the classpath
    var requests = ClientHttpRequestFactoryBuilder.jdk().build(settings);
    this.http = RestClient.builder().requestFactory(requests).build();
  }

  /**
   * Posts a signed payload with the headers of Standard Webhooks.
   *
   * @param timestamp the time of the attempt in Unix seconds
   * @return the status of the answer, or why there was none
   */
  Response post(
      URI url,
      String contentType,
      String webhookId,
      long timestamp,
      String signature,
      byte[] payload) {
    try {
      Integer status =
          http.post()
              .uri(url)
              .contentType(MediaType.parseMediaType(contentType))
              .header("webhook-id", webhookId)
              .header("webhook-timestamp", Long.toString(timestamp))
              .header("webhook-signature", signature)
              .body(payload)
              .exchange((request, response) -> response.getStatusCode().value());
      return new Response.Answered(Objects.requireNonNull(status));
    } catch (RestClientException | FilteredHostException failure) {
      return failed(failure);
    }
  }

  private static Response failed(RuntimeException failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      var known = known(cause);
      if (known != null) {
        return known;
      }
    }
    var detail =
        Objects.requireNonNullElse(
            NestedExceptionUtils.getMostSpecificCause(failure).getMessage(), "Request failed");
    return new Response.Unreachable(
        detail.length() <= MAX_ERROR_LENGTH ? detail : detail.substring(0, MAX_ERROR_LENGTH));
  }

  /** The response for a failure that the exception names, or {@code null} if it names none. */
  private static @Nullable Response known(Throwable cause) {
    return switch (cause) {
      // the JDK client reports a host that doesn't resolve the same way
      case FilteredHostException blocked when resolves(blocked.getHost()) ->
          new Response.Refused("The host does not resolve to a public address");
      case FilteredHostException _, UnknownHostException _ ->
          new Response.Unreachable("Unknown host");
      case HttpConnectTimeoutException _ -> new Response.Unreachable("Connection timed out");
      case HttpTimeoutException _ -> new Response.Unreachable("No answer within the timeout");
      case ConnectException _ -> new Response.Unreachable("Connection failed");
      default -> null;
    };
  }

  private static boolean resolves(String host) {
    try {
      InetAddress.getByName(host); // answered from the JVM's DNS cache, which the check filled
      return true;
    } catch (UnknownHostException unknown) {
      return false;
    }
  }

  /** What an attempt achieved. */
  sealed interface Response {

    /** The receiver answered with a status. */
    record Answered(int statusCode) implements Response {}

    /** No answer, e.g. a timeout; a later attempt may pass. */
    record Unreachable(String error) implements Response {}

    /** Not sent because the receiver's address isn't public; no attempt can pass. */
    record Refused(String error) implements Response {}
  }
}
