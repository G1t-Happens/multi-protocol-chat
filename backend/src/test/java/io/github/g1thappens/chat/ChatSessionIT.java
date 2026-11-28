package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.g1thappens.chat.api.stream.ChatCommand;
import io.github.g1thappens.chat.api.stream.ChatEvent;
import io.github.g1thappens.chat.api.stream.ChatSessions;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.github.g1thappens.chat.api.stream.TransportProperties;
import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomService;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.CreateRoom;
import io.github.g1thappens.chat.service.model.PostMessage;
import io.github.g1thappens.chat.service.model.RegisterUser;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * What a bidirectional session guarantees beyond the contracts, which never get to a client that
 * stops reading or to the moment a message is still on its way to the client.
 */
@IntegrationTest
class ChatSessionIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final ChatSessions sessions;
  private final MessageService messages;
  private final TransportProperties properties;
  private final UUID userId;
  private final UUID roomId;

  ChatSessionIT(
      UserService users,
      RoomService rooms,
      MessageService messages,
      ChatSessions sessions,
      TransportProperties properties) {
    this.sessions = sessions;
    this.messages = messages;
    this.properties = properties;
    this.userId =
        users.register(new RegisterUser(TestData.username(), "Chatter", TestData.PASSWORD)).id();
    this.roomId = rooms.create(userId, new CreateRoom(TestData.roomName())).id();
  }

  @Test
  void a_client_that_leaves_its_replies_unread_loses_the_session() {
    var session = sessions.open(userId, StreamMetrics.Transport.WEBSOCKET);

    StepVerifier.create(session.events(), 0) // the client reads nothing
        .then(() -> {
          for (var i = 0; i <= properties.replyBuffer(); i++) {
            session.handle(new ChatCommand.Leave("leave-" + i, roomId)); // each one gets an ack
          }
        })
        .expectError(SubscriberOverflowException.class)
        .verify(TIMEOUT);
  }

  /**
   * The client leaves and joins again while the transport is still writing a message of the room to
   * it, like a client that switches rooms quickly.
   */
  @Test
  void rejoining_a_room_while_a_message_is_on_its_way_opens_a_new_feed()
      throws InterruptedException {
    var session = sessions.open(userId, StreamMetrics.Transport.WEBSOCKET);
    var received = new CopyOnWriteArrayList<Long>();
    var writing = new CountDownLatch(1);
    var written = new CountDownLatch(1);
    var connection =
        session
            .events()
            .subscribe(event -> {
              if (event instanceof ChatEvent.MessageAdded added) {
                received.add(added.message().seq());
                writing.countDown();
                waitFor(written); // a transport still busy writing the first message
              }
            });
    try {
      session.handle(new ChatCommand.Join("join", roomId, null));
      post("First");
      assertThat(writing.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();

      session.handle(new ChatCommand.Leave("leave", roomId));
      session.handle(new ChatCommand.Join("rejoin", roomId, 1L));
      written.countDown();
      post("Second");

      await().atMost(TIMEOUT).until(() -> received.contains(2L));
      assertThat(received).isEqualTo(List.of(1L, 2L));
    } finally {
      written.countDown();
      connection.dispose();
    }
  }

  private void post(String text) {
    messages.post(userId, new PostMessage(roomId, text, null));
  }

  private static void waitFor(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }
}
