package io.github.g1thappens.chat.api.rpc;

import io.github.g1thappens.chat.api.ErrorCode;
import java.util.Objects;

/**
 * A request that hRPC itself refuses before any call runs: it names an RPC that doesn't exist or
 * breaks a rule of the specification. A failing call, on the other hand, is a {@code
 * ChatException}.
 *
 * <p>Each one carries its identifier for {@code hrpc.v1.Error}. Those starting with {@code hrpc.}
 * come from the specification's {@code ERRORS.md}, which reserves the prefix.
 */
public final class HrpcException extends RuntimeException {

  private final String identifier;
  private final ErrorCode code;

  private HrpcException(String identifier, ErrorCode code, String message) {
    super(message);
    this.identifier = identifier;
    this.code = code;
  }

  /** The path names no RPC of this API. */
  public static HrpcException notFound(String message) {
    return new HrpcException("hrpc.not-found", ErrorCode.NOT_FOUND, message);
  }

  /** The request for a unary RPC isn't what the specification requires. */
  public static HrpcException badUnaryRequest(String message) {
    return new HrpcException("hrpc.http.bad-unary-request", ErrorCode.INVALID_ARGUMENT, message);
  }

  /** The handshake for a streaming RPC isn't what the specification requires. */
  public static HrpcException badStreamingRequest(String message) {
    return new HrpcException(
        "hrpc.http.bad-streaming-request", ErrorCode.INVALID_ARGUMENT, message);
  }

  /**
   * The request message exceeds the size limit. The specification has no identifier for that: its
   * {@code hrpc.resource-exhausted} is for quotas and rate limits and goes with 429. So the request
   * fails with the error code of this API, as in every other protocol.
   */
  public static HrpcException tooLarge(String message) {
    var code = ErrorCode.RESOURCE_EXHAUSTED;
    return new HrpcException(code.value(), code, message);
  }

  String identifier() {
    return identifier;
  }

  /** The closest error code of the API, which decides the HTTP status. */
  ErrorCode code() {
    return code;
  }

  /** Never {@code null}, every refusal explains itself to the client. */
  @Override
  public String getMessage() {
    return Objects.requireNonNull(super.getMessage());
  }
}
