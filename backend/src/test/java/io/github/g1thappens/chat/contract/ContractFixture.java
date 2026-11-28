package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.TestUser;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.provider.Arguments;
import org.springframework.grpc.client.GrpcChannelFactory;

/** A registered and logged-in user with a client for every request and every stream protocol. */
final class ContractFixture {

  private final UUID userId;
  private final List<RequestClient> requestClients;
  private final List<StreamClient> streamClients;

  private ContractFixture(
      UUID userId, List<RequestClient> requestClients, List<StreamClient> streamClients) {
    this.userId = userId;
    this.requestClients = List.copyOf(requestClients);
    this.streamClients = List.copyOf(streamClients);
  }

  /**
   * Registers a new user and gives every client its access token.
   *
   * @param port the HTTP port of the application
   * @param grpcChannels the test transport, whose channels all go to the in-process gRPC server
   */
  static ContractFixture create(int port, GrpcChannelFactory grpcChannels) {
    var grpc = grpcChannels.createChannel("chat");
    var user = TestUser.register(port);
    var token = user.accessToken();
    return new ContractFixture(
        user.id(),
        List.of(
            new RestRequestClient(port, token),
            new GraphQlRequestClient(port, token),
            new GrpcRequestClient(grpc, token),
            new HrpcRequestClient(port, token)),
        List.of(
            new SseStreamClient(port, token),
            new WebSocketStreamClient(port, token),
            new GraphQlStreamClient(port, token),
            new GrpcStreamClient(grpc, token),
            new GrpcChatClient(grpc, token),
            new HrpcStreamClient(port, token),
            new HrpcChatClient(port, token)));
  }

  UUID userId() {
    return userId;
  }

  List<RequestClient> requestClients() {
    return requestClients;
  }

  /** Arguments for parameterized tests, shown with the protocol name. */
  Stream<Named<RequestClient>> namedRequestClients() {
    return requestClients.stream().map(client -> Named.of(client.name(), client));
  }

  Stream<Named<StreamClient>> namedStreamClients() {
    return streamClients.stream().map(client -> Named.of(client.name(), client));
  }

  /** Every request protocol as sender paired with every stream protocol as receiver. */
  Stream<Arguments> senderReceiverPairs() {
    return requestClients.stream()
        .flatMap(sender ->
            streamClients.stream()
                .map(receiver ->
                    Arguments.of(
                        Named.of(sender.name(), sender), Named.of(receiver.name(), receiver))));
  }
}
