package io.github.g1thappens.chat.contract;

import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.ClientResponseObserver;
import reactor.core.publisher.FluxSink;

/**
 * Feeds the responses of a streaming gRPC call into a {@code Flux}. Cancelling the {@code Flux}
 * cancels the call, and a status that ends the call fails the {@code Flux} with a {@link
 * ProtocolError}.
 */
final class GrpcResponses<RequestT, ResponseT>
    implements ClientResponseObserver<RequestT, ResponseT> {

  private final FluxSink<ResponseT> sink;

  GrpcResponses(FluxSink<ResponseT> sink) {
    this.sink = sink;
  }

  @Override
  public void beforeStart(ClientCallStreamObserver<RequestT> requests) {
    sink.onCancel(() -> requests.cancel("The subscriber cancelled", null));
  }

  @Override
  public void onNext(ResponseT response) {
    sink.next(response);
  }

  @Override
  public void onError(Throwable failure) {
    if (!sink.isCancelled()) { // a cancelled call ends with CANCELLED, which nobody is waiting for
      sink.error(ProtocolError.fromGrpcStatus(failure));
    }
  }

  @Override
  public void onCompleted() {
    sink.complete();
  }
}
