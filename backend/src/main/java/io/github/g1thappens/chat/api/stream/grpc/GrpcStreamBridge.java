package io.github.g1thappens.chat.api.stream.grpc;

import io.grpc.StatusException;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.reactivestreams.Subscription;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;

/**
 * Writes a {@link Flux} to the response stream of a gRPC call, only as fast as the client reads.
 *
 * <p>gRPC never blocks a writer, it buffers without limit and only tells whether the call is ready
 * for more. So the bridge requests one element at a time and only while the call is ready,
 * otherwise it waits until gRPC reports it ready again. What the client hasn't read stays in
 * bounded buffers before the bridge: those of its room subscriptions and, in a chat, the session's
 * reply buffer. An overflow of either ends the stream.
 *
 * <p>The bridge is the only writer of the response stream, which must never be used by two threads
 * at once: elements, completion and failure all come through the one subscription. However the call
 * ends, by cancellation, deadline or its own completion, the subscription ends with it.
 */
final class GrpcStreamBridge<T> extends BaseSubscriber<T> {

  private final ServerCallStreamObserver<T> responses;
  private final Function<Throwable, StatusException> statuses;

  /** Whether a requested element is still on its way, so no second one gets requested. */
  private final AtomicBoolean awaitingElement = new AtomicBoolean();

  private GrpcStreamBridge(
      ServerCallStreamObserver<T> responses, Function<Throwable, StatusException> statuses) {
    this.responses = responses;
    this.statuses = statuses;
  }

  /**
   * Subscribes to the source and writes it to the response stream. Call it from the service method,
   * since gRPC only accepts the handlers of a call until that method returns.
   *
   * @param statuses maps a failure of the source to the status that ends the call
   */
  static <T> void write(
      Flux<T> source,
      StreamObserver<T> responseObserver,
      Function<Throwable, StatusException> statuses) {
    var bridge = new GrpcStreamBridge<>((ServerCallStreamObserver<T>) responseObserver, statuses);
    bridge.responses.setOnReadyHandler(bridge::requestWhenReady);
    bridge.responses.setOnCancelHandler(bridge::dispose);
    bridge.responses.setOnCloseHandler(bridge::dispose);
    source.subscribe(bridge);
  }

  @Override
  protected void hookOnSubscribe(Subscription subscription) {
    requestWhenReady();
  }

  @Override
  protected void hookOnNext(T response) {
    awaitingElement.set(false);
    responses.onNext(response);
    requestWhenReady();
  }

  @Override
  protected void hookOnComplete() {
    responses.onCompleted();
  }

  @Override
  protected void hookOnError(Throwable failure) {
    responses.onError(statuses.apply(failure));
  }

  /**
   * Runs after each element and whenever gRPC reports the call ready, possibly on two threads at
   * the same time; the flag lets only one of them request.
   */
  private void requestWhenReady() {
    if (responses.isReady() && awaitingElement.compareAndSet(false, true)) {
      request(1);
    }
  }
}
