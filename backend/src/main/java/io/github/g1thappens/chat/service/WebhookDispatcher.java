package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.domain.Webhook;
import io.github.g1thappens.chat.domain.WebhookDelivery;
import io.github.g1thappens.chat.persistence.WebhookDeliveryRepository;
import io.github.g1thappens.chat.persistence.WebhookRepository;
import io.github.g1thappens.chat.service.WebhookHttpClient.Response;
import io.github.g1thappens.chat.service.model.WebhookRetryException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Delivers events to the webhooks of their room, signed after Standard Webhooks, at least once.
 *
 * <p>Every webhook gets one delivery per event. Its ID is the {@code webhook-id} of every attempt,
 * so a receiver can detect a repeated delivery, and a settled delivery is never attempted again.
 * How an attempt ends depends on the outcome:
 *
 * <ul>
 *   <li>2xx: the delivery succeeded and the webhook's failure count starts over.
 *   <li>408, 429, 5xx or no answer at all: the delivery stays pending, a later attempt may pass.
 *   <li>410 Gone: the receiver wants no more webhooks, so the delivery fails and the webhook
 *       deactivates itself.
 *   <li>Any other answer, or a receiver without a public address: the same request won't pass, so
 *       the delivery fails, which counts against the webhook.
 * </ul>
 *
 * <p>Network calls never run inside a transaction: the database steps run in short transactions of
 * their own, the requests in between. Every transaction locks the webhooks of an event in ID order,
 * so two transactions never wait for each other in a circle.
 */
@Service
public class WebhookDispatcher {

  private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);

  private final WebhookRepository webhooks;
  private final WebhookDeliveryRepository deliveries;
  private final WebhookHttpClient http;
  private final TransactionTemplate transactions;
  private final WebhookProperties properties;
  private final Clock clock;
  private final Counter succeeded;
  private final Counter retried;
  private final Counter failed;

  public WebhookDispatcher(
      WebhookRepository webhooks,
      WebhookDeliveryRepository deliveries,
      WebhookHttpClient http,
      TransactionTemplate transactions,
      WebhookProperties properties,
      Clock clock,
      MeterRegistry meterRegistry) {
    this.webhooks = webhooks;
    this.deliveries = deliveries;
    this.http = http;
    this.transactions = transactions;
    this.properties = properties;
    this.clock = clock;
    this.succeeded = deliveryCounter(meterRegistry, "success");
    this.retried = deliveryCounter(meterRegistry, "retry");
    this.failed = deliveryCounter(meterRegistry, "failed");
  }

  /**
   * Delivers an event to the webhooks of its room, i.e. to each one that existed when the event
   * occurred and is active. A delivery is attempted at most {@code maxAttempts} times, also across
   * repeated calls for the same event, e.g. a redelivery after a crash.
   *
   * @param occurredAt when the event occurred; a webhook registered later does not receive it
   * @param payload the event exactly as received, so that the signature covers what was published
   * @throws WebhookRetryException if a delivery is still pending: the caller calls again after a
   *     backoff, which skips the settled deliveries
   */
  public void deliver(
      UUID eventId, UUID roomId, Instant occurredAt, String contentType, byte[] payload) {
    var prepared =
        Objects.requireNonNull(transactions.execute(_ -> prepare(eventId, roomId, occurredAt)));
    failed.increment(prepared.cancelled());
    var pending = 0;
    for (var delivery : prepared.open()) {
      // a delivery that used up its attempts (after a redelivery of the event) isn't attempted
      // again; it stays pending, so the caller's last retry ends in giveUp, which fails it
      if (delivery.attempts() >= properties.maxAttempts()
          || !attempt(delivery, contentType, payload)) {
        pending++;
      }
    }
    if (pending > 0) {
      throw new WebhookRetryException(eventId, pending);
    }
  }

  /**
   * Gives up the still pending deliveries of an event once its retries are used up. They fail,
   * which counts against their webhooks.
   */
  public void giveUp(UUID eventId) {
    var givenUp =
        Objects.requireNonNull(
            transactions.execute(_ -> {
              var now = clock.instant();
              var pending =
                  deliveries.findByEventId(eventId).stream()
                      .filter(WebhookDelivery::isPending)
                      .sorted(Comparator.comparing(WebhookDelivery::getWebhookId))
                      .toList();
              for (var delivery : pending) {
                delivery.markFailed(now);
                webhooks
                    .findForUpdate(delivery.getWebhookId())
                    .ifPresent(webhook -> recordFailure(webhook, Outcome.FAILED));
              }
              return pending.size();
            }));
    failed.increment(givenUp);
  }

  /**
   * The pending deliveries of an event, after creating the missing ones. A delivery whose webhook
   * was deactivated in the meantime fails without another attempt.
   */
  private Prepared prepare(UUID eventId, UUID roomId, Instant occurredAt) {
    var existing =
        deliveries.findByEventId(eventId).stream()
            .collect(Collectors.toMap(WebhookDelivery::getWebhookId, Function.identity()));
    var now = clock.instant();
    var open = new ArrayList<OpenDelivery>();
    var cancelled = 0;
    var roomWebhooks =
        webhooks.findByRoomId(roomId).stream()
            .sorted(Comparator.comparing(Webhook::getId)) // inserting a delivery locks its webhook
            .toList();
    for (var webhook : roomWebhooks) {
      var delivery = existing.get(webhook.getId());
      if (delivery == null) {
        if (!webhook.isActive() || webhook.getCreatedAt().isAfter(occurredAt)) {
          continue;
        }
        delivery = deliveries.save(new WebhookDelivery(webhook.getId(), eventId, now));
      }
      if (!delivery.isPending()) {
        continue;
      }
      if (!webhook.isActive()) {
        delivery.markFailed(now);
        cancelled++;
        continue;
      }
      open.add(
          new OpenDelivery(
              delivery.getId(),
              webhook.getId(),
              URI.create(webhook.getUrl()),
              webhook.getSecret(),
              delivery.getAttempts()));
    }
    return new Prepared(open, cancelled);
  }

  /**
   * Sends one attempt and records its outcome.
   *
   * @return whether the delivery is settled
   */
  private boolean attempt(OpenDelivery delivery, String contentType, byte[] payload) {
    var webhookId = delivery.id().toString();
    var timestamp = clock.instant().getEpochSecond();
    var signature = WebhookSigner.sign(delivery.secret(), webhookId, timestamp, payload);
    var response = http.post(delivery.url(), contentType, webhookId, timestamp, signature, payload);
    var outcome = Outcome.of(response);
    transactions.executeWithoutResult(_ -> record(delivery, response, outcome));
    switch (outcome) {
      case SUCCEEDED -> succeeded.increment();
      case RETRY -> retried.increment();
      case GONE, FAILED -> failed.increment();
    }
    return outcome != Outcome.RETRY;
  }

  private void record(OpenDelivery open, Response response, Outcome outcome) {
    // the lock serializes the failure count, which parallel events update
    var webhook = webhooks.findForUpdate(open.webhookId()).orElse(null);
    var delivery = deliveries.findById(open.id()).orElse(null);
    if (webhook == null || delivery == null || !delivery.isPending()) {
      return; // deleted in the meantime, or settled by a parallel delivery of the same event
    }
    var now = clock.instant();
    switch (response) {
      case Response.Answered(var statusCode) -> delivery.recordAttempt(statusCode, null, now);
      case Response.Unreachable(var error) -> delivery.recordAttempt(null, error, now);
      case Response.Refused(var error) -> delivery.recordAttempt(null, error, now);
    }
    switch (outcome) {
      case SUCCEEDED -> {
        delivery.markSucceeded(now);
        webhook.recordSuccess();
      }
      case RETRY -> {} // stays pending
      case GONE, FAILED -> {
        delivery.markFailed(now);
        recordFailure(webhook, outcome);
      }
    }
  }

  private void recordFailure(Webhook webhook, Outcome outcome) {
    var wasActive = webhook.isActive();
    if (outcome == Outcome.GONE) {
      webhook.recordGone();
    } else {
      webhook.recordFailure(properties.failureThreshold());
    }
    if (wasActive && !webhook.isActive()) {
      log.atInfo()
          .addKeyValue("webhookId", webhook.getId())
          .addKeyValue("roomId", webhook.getRoomId())
          .addKeyValue("consecutiveFailures", webhook.getConsecutiveFailures())
          .log("Webhook deactivated");
    }
  }

  private static Counter deliveryCounter(MeterRegistry registry, String outcome) {
    return Counter.builder("chat.webhooks.deliveries")
        .description("Webhook delivery attempts by outcome; failed also counts given-up deliveries")
        .tag("outcome", outcome)
        .register(registry);
  }

  /** How an attempt ends a delivery. */
  private enum Outcome {
    SUCCEEDED,
    RETRY,
    GONE,
    FAILED;

    static Outcome of(Response response) {
      return switch (response) {
        case Response.Answered(var status) when status >= 200 && status < 300 -> SUCCEEDED;
        case Response.Answered(var status) when status == 410 -> GONE;
        case Response.Answered(var status) when status == 408 || status == 429 || status >= 500 ->
            RETRY;
        case Response.Answered _ -> FAILED; // any other 3xx or 4xx, the same request won't pass
        case Response.Unreachable _ -> RETRY;
        case Response.Refused _ -> FAILED;
      };
    }
  }

  /** The deliveries of an event to attempt, and how many failed without an attempt. */
  private record Prepared(List<OpenDelivery> open, int cancelled) {

    Prepared {
      open = List.copyOf(open);
    }
  }

  /** A pending delivery with what an attempt needs. {@code toString()} never reveals the secret. */
  private record OpenDelivery(UUID id, UUID webhookId, URI url, String secret, int attempts) {

    @Override
    public String toString() {
      return "OpenDelivery[id=%s, webhookId=%s, url=%s, secret=***, attempts=%s]"
          .formatted(id, webhookId, url, attempts);
    }
  }
}
