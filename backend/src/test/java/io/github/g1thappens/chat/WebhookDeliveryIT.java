package io.github.g1thappens.chat;

import static io.github.g1thappens.chat.WebhookReceiver.Answer.after;
import static io.github.g1thappens.chat.WebhookReceiver.Answer.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

/**
 * Delivers posted messages to a local receiver: signed after Standard Webhooks, retried with the
 * same {@code webhook-id} after a retryable failure, given up into the dead letter queue after the
 * last attempt, and deactivated when the receiver keeps refusing.
 */
@IntegrationTest
class WebhookDeliveryIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(15);

  private final TestUser user;
  private final RabbitTemplate rabbit;
  private WebhookReceiver receiver;

  WebhookDeliveryIT(@LocalServerPort int port, RabbitTemplate rabbit) {
    this.user = TestUser.register(port);
    this.rabbit = rabbit;
  }

  @BeforeEach
  void startReceiver() throws IOException {
    receiver = WebhookReceiver.start();
  }

  @AfterEach
  void stopReceiver() {
    receiver.close();
  }

  @Test
  void delivers_each_message_as_a_cloud_event_signed_after_standard_webhooks() {
    var url = receiver.endpoint(status(204));
    var room = createRoom();
    var webhook = register(room, url);

    var message = post(room, "Hello, webhook");

    var delivery = awaitDelivery(room, webhook, settled -> settled.status().equals("SUCCESS"));
    var request = receiver.requests(url).getFirst();
    var webhookId = Objects.requireNonNull(request.header("webhook-id"));
    var timestamp = Long.parseLong(Objects.requireNonNull(request.header("webhook-timestamp")));
    assertThat(request.header("Content-Type")).isEqualTo("application/cloudevents+json");
    assertThat(webhookId).isEqualTo(delivery.id().toString());
    assertThat(timestamp).isCloseTo(Instant.now().getEpochSecond(), within(60L));
    assertThat(request.header("webhook-signature"))
        .isEqualTo(StandardWebhooks.sign(webhook.secret(), webhookId, timestamp, request.body()));
    var event = JsonMapper.shared().readValue(request.body(), Event.class);
    assertThat(event.id()).isEqualTo(delivery.eventId());
    assertThat(event.type()).isEqualTo("io.github.g1thappens.chat.message.posted.v1");
    assertThat(event.data())
        .isEqualTo(new EventData(message.id(), room, message.seq(), "Hello, webhook"));
    assertThat(delivery.attempts()).isEqualTo(1);
  }

  @Test
  void attempts_again_after_a_503_with_the_same_webhook_id() {
    var url = receiver.endpoint(status(503), status(200));
    var room = createRoom();
    var webhook = register(room, url);

    post(room, "Second time lucky");

    var delivery = awaitDelivery(room, webhook, settled -> settled.status().equals("SUCCESS"));
    assertThat(delivery.attempts()).isEqualTo(2);
    assertThat(receiver.requests(url))
        .extracting(request -> request.header("webhook-id"))
        .containsExactly(delivery.id().toString(), delivery.id().toString());
  }

  @Test
  void attempts_again_after_a_timeout() {
    var url = receiver.endpoint(after(Duration.ofSeconds(3), 200), status(200));
    var room = createRoom();
    var webhook = register(room, url);

    post(room, "Patience");

    var delivery = awaitDelivery(room, webhook, settled -> settled.status().equals("SUCCESS"));
    assertThat(delivery.attempts()).isEqualTo(2);
  }

  @Test
  void gives_up_after_six_attempts_and_moves_the_event_to_the_dead_letter_queue() {
    var url = receiver.endpoint(status(500));
    var room = createRoom();
    var webhook = register(room, url);

    post(room, "Anybody there?");

    var delivery = awaitDelivery(room, webhook, settled -> settled.status().equals("FAILED"));
    assertThat(delivery.attempts()).isEqualTo(6);
    assertThat(delivery.lastStatusCode()).isEqualTo(500);
    assertThat(receiver.requests(url)).hasSize(6);
    assertThat(webhook(room, webhook)).isEqualTo(new Webhook(true, 1));
    await()
        .atMost(TIMEOUT)
        .until(
            () -> rabbit.receive("chat.webhooks.dlq", 100),
            deadLetter ->
                deadLetter != null
                    && delivery
                        .eventId()
                        .toString()
                        .equals(deadLetter.getMessageProperties().getMessageId()));
  }

  @Test
  void deactivates_the_webhook_after_five_failed_deliveries_in_a_row() {
    var url = receiver.endpoint(status(400));
    var room = createRoom();
    var webhook = register(room, url);

    for (var i = 1; i <= 5; i++) {
      post(room, "Refused " + i);
    }

    var refused = await().atMost(TIMEOUT).until(() -> webhook(room, webhook), w -> !w.active());
    assertThat(refused.consecutiveFailures()).isEqualTo(5);
  }

  @Test
  void deactivates_the_webhook_at_once_when_the_receiver_is_gone() {
    var url = receiver.endpoint(status(410));
    var room = createRoom();
    var webhook = register(room, url);

    post(room, "Still there?");

    await().atMost(TIMEOUT).until(() -> webhook(room, webhook), w -> !w.active());
    assertThat(receiver.requests(url)).hasSize(1);
  }

  private UUID createRoom() {
    var room =
        user.api()
            .post()
            .uri("/api/v1/rooms")
            .body(Map.of("name", TestData.roomName()))
            .retrieve()
            .body(Created.class);
    return Objects.requireNonNull(room).id();
  }

  private CreatedWebhook register(UUID roomId, String url) {
    var webhook =
        user.api()
            .post()
            .uri("/api/v1/rooms/{roomId}/webhooks", roomId)
            .body(Map.of("url", url))
            .retrieve()
            .body(CreatedWebhook.class);
    return Objects.requireNonNull(webhook);
  }

  private Message post(UUID roomId, String text) {
    var message =
        user.api()
            .post()
            .uri("/api/v1/rooms/{roomId}/messages", roomId)
            .body(Map.of("text", text))
            .retrieve()
            .body(Message.class);
    return Objects.requireNonNull(message);
  }

  private Webhook webhook(UUID roomId, CreatedWebhook webhook) {
    var current =
        user.api()
            .get()
            .uri("/api/v1/rooms/{roomId}/webhooks/{webhookId}", roomId, webhook.id())
            .retrieve()
            .body(Webhook.class);
    return Objects.requireNonNull(current);
  }

  /** Waits until the only delivery of the webhook is in the expected state. */
  private Delivery awaitDelivery(
      UUID roomId, CreatedWebhook webhook, Predicate<Delivery> expected) {
    var delivery =
        await()
            .atMost(TIMEOUT)
            .until(
                () -> {
                  var deliveries =
                      user.api()
                          .get()
                          .uri(
                              "/api/v1/rooms/{roomId}/webhooks/{webhookId}/deliveries",
                              roomId,
                              webhook.id())
                          .retrieve()
                          .body(Deliveries.class);
                  var items = Objects.requireNonNull(deliveries).items();
                  return items.size() == 1 && expected.test(items.getFirst())
                      ? items.getFirst()
                      : null;
                },
                Objects::nonNull);
    return Objects.requireNonNull(delivery);
  }

  record Created(UUID id) {}

  record CreatedWebhook(UUID id, String secret) {}

  record Message(UUID id, long seq) {}

  record Webhook(boolean active, int consecutiveFailures) {}

  record Deliveries(List<Delivery> items) {}

  record Delivery(
      UUID id, UUID eventId, String status, int attempts, @Nullable Integer lastStatusCode) {}

  record Event(UUID id, String type, EventData data) {}

  record EventData(UUID messageId, UUID roomId, long seq, String text) {}
}
