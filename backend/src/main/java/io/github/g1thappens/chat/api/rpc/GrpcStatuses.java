package io.github.g1thappens.chat.api.rpc;

import io.github.g1thappens.chat.api.RequestIds;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.StatusProto;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Turns failures into gRPC statuses, in this one place, for calls and streams alike.
 *
 * <p>Every status follows AIP-193 and has the details described at {@link RpcFailure#toStatus}: the
 * shared error code, the request ID and, for invalid input, the fields. Expected failures are
 * results and aren't logged; an unexpected one is logged once and goes out as {@code INTERNAL}
 * without details.
 */
@Component
public final class GrpcStatuses {

  private final RequestIds requestIds;

  public GrpcStatuses(RequestIds requestIds) {
    this.requestIds = requestIds;
  }

  /** The status for a failure of the current call. */
  public StatusException of(Throwable failure) {
    return of(failure, requestIds.current());
  }

  /**
   * A mapping for the failures of a stream. They happen later and on other threads that don't know
   * the call anymore, so the mapping keeps the request ID of the current one.
   */
  public Function<Throwable, StatusException> forCurrentCall() {
    var requestId = requestIds.current();
    return failure -> of(failure, requestId);
  }

  private static StatusException of(Throwable failure, @Nullable String requestId) {
    return switch (failure) {
      // raised by gRPC itself, e.g. CANCELLED when the client is gone, so passed on as is
      case StatusException status -> status;
      case StatusRuntimeException status ->
          new StatusException(status.getStatus(), status.getTrailers());
      default ->
          StatusProto.toStatusException(RpcFailure.of(failure, requestId).toStatus(requestId));
    };
  }
}
