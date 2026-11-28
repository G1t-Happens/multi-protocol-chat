package io.github.g1thappens.chat.api.request.grpc;

import io.github.g1thappens.chat.api.rpc.GrpcStatuses;
import io.grpc.StatusException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;
import org.springframework.stereotype.Component;

/**
 * Handles every exception that leaves a gRPC call, from any service and from the interceptors
 * before it, including a missing or invalid access token.
 *
 * <p>It comes first and handles everything, because the handler that Spring gRPC registers for
 * security exceptions would answer with a bare status, without the details of AIP-193.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
final class GrpcErrorHandler implements GrpcExceptionHandler {

  private final GrpcStatuses statuses;

  GrpcErrorHandler(GrpcStatuses statuses) {
    this.statuses = statuses;
  }

  @Override
  public StatusException handleException(Throwable exception) {
    return statuses.of(exception);
  }
}
