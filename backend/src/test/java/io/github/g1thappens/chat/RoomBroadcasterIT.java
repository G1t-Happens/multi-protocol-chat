package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomBroadcaster;
import io.github.g1thappens.chat.service.RoomService;
import io.github.g1thappens.chat.service.StreamProperties;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.CreateRoom;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.PostMessage;
import io.github.g1thappens.chat.service.model.RegisterUser;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.test.StepVerifier;

/**
 * Delivery guarantees of room subscriptions that the stream contracts can't reach: the resume
 * point, messages whose events overtake each other, and slow subscribers.
 */
@IntegrationTest
class RoomBroadcasterIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  private final RoomBroadcaster broadcaster;
  private final MessageService messages;
  private final TransactionTemplate transactions;
  private final StreamProperties properties;
  private final UUID authorId;
  private final UUID roomId;

  RoomBroadcasterIT(
      UserService users,
      RoomService rooms,
      MessageService messages,
      RoomBroadcaster broadcaster,
      TransactionTemplate transactions,
      StreamProperties properties) {
    this.broadcaster = broadcaster;
    this.messages = messages;
    this.transactions = transactions;
    this.properties = properties;
    this.authorId =
        users
            .register(new RegisterUser(TestData.username(), "Broadcaster", TestData.PASSWORD))
            .id();
    this.roomId = rooms.create(authorId, new CreateRoom(TestData.roomName())).id();
  }

  @Test
  void without_a_resume_point_only_new_messages_arrive() {
    post("Old");

    StepVerifier.create(broadcaster.messages(roomId, null).map(MessageView::text))
        .then(() -> post("New"))
        .expectNext("New")
        .thenCancel()
        .verify(TIMEOUT);
  }

  @Test
  void resume_point_beyond_the_newest_message_is_rejected_before_the_stream_starts() {
    post("Only");

    assertThatThrownBy(() -> broadcaster.messages(roomId, 2L))
        .isInstanceOf(InvalidInputException.class);
  }

  @Test
  void message_whose_event_overtakes_an_earlier_one_arrives_after_it() {
    StepVerifier.create(broadcaster.messages(roomId, null).map(MessageView::seq))
        .then(() -> post("Live"))
        .expectNext(1L) // the subscription is live and caught up
        .then(this::commitTwoMessagesAndBroadcastTheSecondFirst)
        .expectNext(2L, 3L)
        .then(() -> post("Last"))
        .expectNext(4L) // the late event of 2 delivered nothing in between
        .thenCancel()
        .verify(TIMEOUT);
  }

  @Test
  void overflow_ends_only_the_subscription_that_falls_behind() {
    var burst = properties.subscriberBuffer() * 2; // far more than one subscriber can buffer
    var fast =
        broadcaster
            .messages(roomId, null)
            .map(MessageView::seq)
            .take(burst)
            .collectList()
            .toFuture();

    StepVerifier.create(broadcaster.messages(roomId, null), 0) // requests nothing yet
        .then(() -> {
          for (var i = 1; i <= burst; i++) {
            post("Burst " + i);
          }
        })
        .thenRequest(Long.MAX_VALUE) // the buffered messages, then the overflow
        .thenConsumeWhile(message -> true)
        .expectError(SubscriberOverflowException.class)
        .verify(TIMEOUT);

    assertThat(fast)
        .succeedsWithin(TIMEOUT)
        .isEqualTo(LongStream.rangeClosed(1, burst).boxed().toList());
  }

  private void post(String text) {
    messages.post(authorId, new PostMessage(roomId, text, null));
  }

  /**
   * Commits one message and holds back its after-commit callbacks until a second message is
   * committed and broadcast, which is what two concurrent sends may do on their own.
   */
  private void commitTwoMessagesAndBroadcastTheSecondFirst() {
    transactions.executeWithoutResult(status -> {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public int getOrder() {
              return Ordered.HIGHEST_PRECEDENCE; // before the broadcaster's callback
            }

            @Override
            public void afterCommit() {
              // on another thread, this one still holds the committed transaction
              CompletableFuture.runAsync(() -> post("Second"))
                  .orTimeout(TIMEOUT.toSeconds(), TimeUnit.SECONDS)
                  .join();
            }
          });
      post("First");
    });
  }
}
