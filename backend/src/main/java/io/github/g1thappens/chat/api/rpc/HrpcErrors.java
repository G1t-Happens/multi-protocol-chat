package io.github.g1thappens.chat.api.rpc;

import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.api.ProblemDetailsFactory;
import io.github.g1thappens.chat.api.RequestIds;
import io.github.g1thappens.chat.api.proto.hrpc.HrpcProto;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;

/**
 * Turns failures into hRPC errors, in this one place, for calls, handshakes and streams alike.
 *
 * <p>An error is an {@code hrpc.v1.Error}. Its identifier is the shared error code such as {@code
 * not_found}; only what the hRPC specification names itself gets a specification identifier, e.g.
 * {@code hrpc.not-found} for an unknown RPC or {@code hrpc.internal-server-error} for an unexpected
 * failure. The details are the {@code google.rpc.Status} of the gRPC API with the request ID and,
 * for invalid input, the fields: the same bytes that gRPC sends as {@code grpc-status-details-bin},
 * so clients read the errors of both protocols with the same code.
 */
@Component
public final class HrpcErrors {

  private static final String INTERNAL_SERVER_ERROR = "hrpc.internal-server-error";

  private final RequestIds requestIds;
  private final HrpcMessageConverter converter;

  public HrpcErrors(RequestIds requestIds, HrpcMessageConverter converter) {
    this.requestIds = requestIds;
    this.converter = converter;
  }

  /**
   * The error for a stream failure, which is sent as a frame.
   *
   * @param requestId the ID of the handshake request. Stream failures happen later and on other
   *     threads that don't know that request anymore.
   */
  public HrpcProto.Error of(Throwable failure, @Nullable String requestId) {
    var classified = classify(failure, requestId);
    return error(identifier(failure, classified.code()), classified, requestId);
  }

  /**
   * Answers the current HTTP request with the error for a failure, as the specification requires
   * for every failed request, unary or handshake: an unsuccessful status, the error as body, {@code
   * application/hrpc} and {@code Hrpc-Version}.
   */
  public void respond(ServerHttpResponse response, Throwable failure) throws IOException {
    var requestId = requestIds.current();
    var classified = classify(failure, requestId);
    write(
        response,
        ProblemDetailsFactory.statusOf(classified.code()),
        error(identifier(failure, classified.code()), classified, requestId));
  }

  /**
   * Answers the current HTTP request with an error for a status chosen before any hRPC code ran, by
   * Spring Security or the servlet container. The error code follows from the status.
   */
  public void respond(ServerHttpResponse response, HttpStatusCode status, String message)
      throws IOException {
    var code = ProblemDetailsFactory.codeOf(status.value());
    write(
        response,
        status,
        error(identifier(code), new RpcFailure(code, message), requestIds.current()));
  }

  private void write(ServerHttpResponse response, HttpStatusCode status, HrpcProto.Error error)
      throws IOException {
    response.setStatusCode(status);
    converter.write(error, HrpcMessageConverter.MEDIA_TYPE, response);
  }

  private static RpcFailure classify(Throwable failure, @Nullable String requestId) {
    return failure instanceof HrpcException refused
        ? new RpcFailure(refused.code(), refused.getMessage())
        : RpcFailure.of(failure, requestId);
  }

  private static HrpcProto.Error error(
      String identifier, RpcFailure failure, @Nullable String requestId) {
    return HrpcProto.Error.newBuilder()
        .setIdentifier(identifier)
        .setHumanMessage(failure.message())
        .setDetails(failure.toStatus(requestId).toByteString())
        .build();
  }

  private static String identifier(Throwable failure, ErrorCode code) {
    return failure instanceof HrpcException refused ? refused.identifier() : identifier(code);
  }

  private static String identifier(ErrorCode code) {
    return code == ErrorCode.INTERNAL ? INTERNAL_SERVER_ERROR : code.value();
  }
}
