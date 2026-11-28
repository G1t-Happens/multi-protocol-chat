package io.github.g1thappens.chat.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.g1thappens.chat.IntegrationTest;
import io.github.g1thappens.chat.TestData;
import io.github.g1thappens.chat.service.model.MessageView;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.grpc.client.GrpcChannelFactory;
import reactor.test.StepVerifier;

/**
 * Every stream protocol resumes without gaps: reconnecting after the last received message delivers
 * exactly the missed messages, then live ones. A disconnect also releases the subscription on the
 * server. Grows with each protocol.
 */
@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ResumeContractIT {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  /**
   * Messages sent while disconnected. Enough to be in flight at the same time: GraphQL resolves the
   * fields of several messages at once, so their order is at stake.
   */
  private static final int MISSED = 10;

  private final ContractFixture fixture;
  private final MeterRegistry meters;

  ResumeContractIT(
      @LocalServerPort int port, GrpcChannelFactory grpcChannels, MeterRegistry meters) {
    this.fixture = ContractFixture.create(port, grpcChannels);
    this.meters = meters;
  }

  Stream<Named<StreamClient>> streamClients() {
    return fixture.namedStreamClients();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("streamClients")
  void reconnect_after_the_last_received_message_delivers_exactly_the_missed_ones_then_live_ones(
      StreamClient client) {
    var sender = fixture.requestClients().getFirst();
    var room = sender.createRoom(TestData.roomName());
    await().until(() -> activeStreams(client) == 0); // streams of earlier tests have ended

    StepVerifier.create(client.subscribe(room.id(), 0L).map(MessageView::seq))
        .then(() -> sender.postMessage(room.id(), "Before the disconnect", null))
        .expectNext(1L)
        .then(() -> assertThat(activeStreams(client)).isEqualTo(1))
        .thenCancel()
        .verify(TIMEOUT);
    await().untilAsserted(() -> assertThat(activeStreams(client)).isZero());
    for (var i = 1; i <= MISSED; i++) {
      sender.postMessage(room.id(), "Missed " + i, null);
    }

    StepVerifier.create(client.subscribe(room.id(), 1L).map(MessageView::seq))
        .expectNextSequence(LongStream.rangeClosed(2, MISSED + 1).boxed().toList())
        .then(() -> sender.postMessage(room.id(), "After the reconnect", null))
        .expectNext(MISSED + 2L)
        .thenCancel()
        .verify(TIMEOUT);
  }

  private double activeStreams(StreamClient client) {
    return meters.get("chat.streams.active").tag("transport", client.transport()).gauge().value();
  }
}
