package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomService;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.ConflictException;
import io.github.g1thappens.chat.service.model.CreateRoom;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.PostMessage;
import io.github.g1thappens.chat.service.model.RegisterUser;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/**
 * The ordering guarantee that pagination and stream resume rely on: per room, sequence numbers are
 * gapless and unique, also under concurrency, and retries never use one up.
 */
@IntegrationTest
class MessageSequencingIT {

  private static final int SENDERS = 50;

  private final MessageService messages;
  private final UUID authorId;
  private final UUID roomId;

  MessageSequencingIT(UserService users, RoomService rooms, MessageService messages) {
    this.messages = messages;
    this.authorId =
        users.register(new RegisterUser(TestData.username(), "Sequencer", TestData.PASSWORD)).id();
    this.roomId = rooms.create(authorId, new CreateRoom(TestData.roomName())).id();
  }

  @Test
  void parallel_posts_get_gapless_unique_sequence_numbers() {
    var start = new CountDownLatch(1);
    List<Future<MessageView>> sends;
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      sends =
          IntStream.rangeClosed(1, SENDERS)
              .mapToObj(i ->
                  executor.submit(() -> {
                    start.await();
                    return messages.post(authorId, new PostMessage(roomId, "Message " + i, null));
                  }))
              .toList();
      start.countDown();
    } // waits for all sends

    assertThat(sends.stream().map(Future::resultNow).map(MessageView::seq))
        .containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, SENDERS).boxed().toList());
  }

  @Test
  void retry_returns_the_original_message_without_consuming_a_sequence_number() {
    var original = messages.post(authorId, new PostMessage(roomId, "Hello", "c-1"));

    var retry = messages.post(authorId, new PostMessage(roomId, "Hello", "c-1"));
    var next = messages.post(authorId, new PostMessage(roomId, "Next", null));

    assertThat(retry).isEqualTo(original);
    assertThat(next.seq()).isEqualTo(original.seq() + 1);
  }

  @Test
  void reusing_a_client_message_id_for_another_text_conflicts() {
    messages.post(authorId, new PostMessage(roomId, "Hello", "c-1"));

    assertThatThrownBy(() -> messages.post(authorId, new PostMessage(roomId, "Bye", "c-1")))
        .isInstanceOf(ConflictException.class);
  }
}
