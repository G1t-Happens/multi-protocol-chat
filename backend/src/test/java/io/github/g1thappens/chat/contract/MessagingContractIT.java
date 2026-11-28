package io.github.g1thappens.chat.contract;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.g1thappens.chat.IntegrationTest;
import io.github.g1thappens.chat.TestData;
import io.github.g1thappens.chat.service.model.MessageView;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.grpc.client.GrpcChannelFactory;
import reactor.test.StepVerifier;

/**
 * Every protocol stores, reads and streams messages the same way. Grows with each protocol: a new
 * client joins every case automatically, as sender and as receiver.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MessagingContractIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final ContractFixture fixture;

  MessagingContractIT(@LocalServerPort int port, GrpcChannelFactory grpcChannels) {
    this.fixture = ContractFixture.create(port, grpcChannels);
  }

  Stream<Named<RequestClient>> requestClients() {
    return fixture.namedRequestClients();
  }

  Stream<Arguments> senderReceiverPairs() {
    return fixture.senderReceiverPairs();
  }

  @ParameterizedTest(name = "{0} sends, {1} receives")
  @MethodSource("senderReceiverPairs")
  void message_sent_via_one_protocol_arrives_exactly_once_via_another(
      RequestClient sender, StreamClient receiver) {
    var room = sender.createRoom(TestData.roomName());
    var clientMessageId = UUID.randomUUID().toString();
    var received = new CopyOnWriteArrayList<MessageView>();

    // from the first message on, so the subscription can't miss the send by starting late
    StepVerifier.create(receiver.subscribe(room.id(), 0L))
        .then(() -> sender.postMessage(room.id(), "Hello via " + sender.name(), clientMessageId))
        .consumeNextWith(received::add)
        .then(() -> sender.postMessage(room.id(), "Hello via " + sender.name(), clientMessageId))
        .then(() -> sender.postMessage(room.id(), "Next", null))
        .consumeNextWith(received::add) // the retry in between delivered nothing
        .thenCancel()
        .verify(TIMEOUT);

    assertThat(received)
        .extracting(MessageView::text)
        .containsExactly("Hello via " + sender.name(), "Next");
    assertThat(received)
        .as("identical to the stored messages")
        .containsExactlyElementsOf(sender.listMessages(room.id(), 10, null).items().reversed());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("requestClients")
  void message_sent_via_one_protocol_is_listed_identically_by_every_protocol(RequestClient sender) {
    var room = sender.createRoom(TestData.roomName());

    var sent = sender.postMessage(room.id(), "Hello via " + sender.name(), "c-1");

    assertThat(sent.seq()).isEqualTo(1);
    assertThat(sent.authorId()).isEqualTo(fixture.userId());
    for (var reader : fixture.requestClients()) {
      assertThat(reader.listMessages(room.id(), 10, null).items())
          .as("listed via %s", reader.name())
          .containsExactly(sent);
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("requestClients")
  void retry_with_the_same_client_message_id_returns_the_original_without_duplicate(
      RequestClient sender) {
    var room = sender.createRoom(TestData.roomName());
    var clientMessageId = UUID.randomUUID().toString();
    var original = sender.postMessage(room.id(), "Exactly once", clientMessageId);

    var retry = sender.postMessage(room.id(), "Exactly once", clientMessageId);

    assertThat(retry).isEqualTo(original);
    assertThat(sender.listMessages(room.id(), 10, null).items()).containsExactly(original);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("requestClients")
  void pagination_walks_three_pages_newest_first_without_gaps(RequestClient client) {
    var room = client.createRoom(TestData.roomName());
    for (var i = 1; i <= 7; i++) {
      client.postMessage(room.id(), "Message " + i, null);
    }

    var first = client.listMessages(room.id(), 3, null);
    var second = client.listMessages(room.id(), 3, first.nextCursor());
    var third = client.listMessages(room.id(), 3, second.nextCursor());

    assertThat(Stream.of(first, second, third).flatMap(page -> page.items().stream()))
        .extracting(MessageView::seq)
        .containsExactly(7L, 6L, 5L, 4L, 3L, 2L, 1L);
    assertThat(third.nextCursor()).isNull();
  }
}
