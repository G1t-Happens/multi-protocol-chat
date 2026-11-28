package io.github.g1thappens.chat.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of outgoing webhooks and incoming hooks.
 *
 * @param connectTimeout max wait for a receiver to accept the connection
 * @param readTimeout max wait for the status of an answer; the body is never read
 * @param maxAttempts max attempts per delivery, including the first
 * @param initialBackoff wait before the second attempt; each further wait doubles, and each one
 *     varies by up to half its length, so the retries of many deliveries spread out
 * @param maxBackoff max wait between two attempts
 * @param failureThreshold deliveries failing in a row until a webhook deactivates itself
 * @param listenerConcurrency events delivered at the same time; an event in retry blocks one of
 *     them for its backoff
 * @param signatureTolerance how far the timestamp of a signed incoming request may be from now,
 *     which limits replays
 * @param allowInsecureHttp whether webhook URLs may use plain {@code http}, like in local
 *     development
 * @param allowPrivateAddresses whether webhooks may reach private, loopback and link-local
 *     addresses; only for tests with a local receiver, since it turns off the protection against
 *     server-side request forgery
 */
@ConfigurationProperties("chat.webhooks")
public record WebhookProperties(
    @DefaultValue("3s") Duration connectTimeout,
    @DefaultValue("5s") Duration readTimeout,
    @DefaultValue("6") int maxAttempts,
    @DefaultValue("2s") Duration initialBackoff,
    @DefaultValue("30s") Duration maxBackoff,
    @DefaultValue("5") int failureThreshold,
    @DefaultValue("4") int listenerConcurrency,
    @DefaultValue("5m") Duration signatureTolerance,
    @DefaultValue("false") boolean allowInsecureHttp,
    @DefaultValue("false") boolean allowPrivateAddresses) {

  public WebhookProperties {
    if (!connectTimeout.isPositive()
        || !readTimeout.isPositive()
        || !initialBackoff.isPositive()
        || maxBackoff.compareTo(initialBackoff) < 0
        || !signatureTolerance.isPositive()) {
      throw new IllegalArgumentException(
          "chat.webhooks timeouts, backoffs and signature-tolerance must be positive, and"
              + " max-backoff at least initial-backoff");
    }
    if (maxAttempts < 1 || failureThreshold < 1 || listenerConcurrency < 1) {
      throw new IllegalArgumentException(
          "chat.webhooks.max-attempts, failure-threshold and listener-concurrency must be"
              + " positive");
    }
  }
}
