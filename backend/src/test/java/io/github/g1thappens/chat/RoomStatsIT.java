package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Room statistics follow the messages through RabbitMQ: every event is counted once, also when the
 * broker delivers it twice, and an unreadable event ends up in the dead letter queue.
 */
@IntegrationTest
class RoomStatsIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final TestUser user;
  private final RabbitTemplate rabbit;
  private final MeterRegistry meters;

  RoomStatsIT(@LocalServerPort int port, RabbitTemplate rabbit, MeterRegistry meters) {
    this.user = TestUser.register(port);
    this.rabbit = rabbit;
    this.meters = meters;
  }

  @Test
  void every_posted_message_is_counted_in_the_statistics_of_its_room() {
    var room = createRoom();

    post(room, "One");
    post(room, "Two");
    var last = post(room, "Three");

    var stats = await().atMost(TIMEOUT).until(() -> stats(room), s -> s.messageCount() == 3);
    assertThat(stats.lastMessageAt()).isEqualTo(last.createdAt());
  }

  @Test
  void an_event_delivered_twice_is_counted_once() {
    var room = createRoom();
    var eventId = UUID.randomUUID().toString();
    var duplicatesBefore = duplicates();

    publish(eventId, messagePosted(eventId, room));
    publish(eventId, messagePosted(eventId, room));

    // the second one only counts as a duplicate once the first one is counted
    await().atMost(TIMEOUT).until(() -> duplicates() > duplicatesBefore);
    assertThat(stats(room).messageCount()).isEqualTo(1);
  }

  @Test
  void an_unreadable_event_goes_to_the_dead_letter_queue() {
    var eventId = UUID.randomUUID().toString();

    publish(eventId, "not a CloudEvent");

    var deadLetter =
        await()
            .atMost(TIMEOUT)
            .until(
                () -> rabbit.receive("chat.stats.dlq", 100),
                message ->
                    message != null
                        && eventId.equals(message.getMessageProperties().getMessageId()));
    assertThat(new String(Objects.requireNonNull(deadLetter).getBody(), StandardCharsets.UTF_8))
        .isEqualTo("not a CloudEvent");
  }

  /** Publishes an event like the application does, as a CloudEvent in structured mode. */
  private void publish(String eventId, String body) {
    rabbit.send(
        "chat.events",
        "message.posted",
        MessageBuilder.withBody(body.getBytes(StandardCharsets.UTF_8))
            .setContentType("application/cloudevents+json")
            .setMessageId(eventId)
            .build());
  }

  private static String messagePosted(String eventId, UUID roomId) {
    var now = Instant.now();
    return """
    {"specversion": "1.0", "id": "%s", "source": "/chat-showcase",
     "type": "io.github.g1thappens.chat.message.posted.v1", "time": "%s",
     "datacontenttype": "application/json",
     "data": {"messageId": "%s", "roomId": "%s", "seq": 1, "authorId": "%s",
              "text": "Twice", "createdAt": "%s"}}
    """
        .formatted(eventId, now, UUID.randomUUID(), roomId, UUID.randomUUID(), now);
  }

  private double duplicates() {
    return meters
        .get("chat.events.consumed")
        .tags("queue", "chat.stats", "outcome", "duplicate")
        .counter()
        .count();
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

  private Stats stats(UUID roomId) {
    var stats =
        user.api().get().uri("/api/v1/rooms/{roomId}/stats", roomId).retrieve().body(Stats.class);
    return Objects.requireNonNull(stats);
  }

  record Created(UUID id) {}

  record Message(Instant createdAt) {}

  record Stats(long messageCount, @Nullable Instant lastMessageAt) {}
}
