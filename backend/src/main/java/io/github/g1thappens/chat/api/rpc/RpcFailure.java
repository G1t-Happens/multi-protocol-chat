package io.github.g1thappens.chat.api.rpc;

import com.google.protobuf.Any;
import com.google.rpc.BadRequest;
import com.google.rpc.Code;
import com.google.rpc.ErrorInfo;
import com.google.rpc.RequestInfo;
import com.google.rpc.Status;
import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.service.model.ChatException;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;

/**
 * A failure in the error codes of the API, before a Protobuf-based protocol gives it its form: gRPC
 * sends it as the status of a call, hRPC inside its own error message.
 *
 * @param violations the invalid fields, named as in the service layer; empty unless the input was
 *     invalid
 */
record RpcFailure(ErrorCode code, String message, List<FieldViolation> violations) {

  private static final Logger log = LoggerFactory.getLogger(RpcFailure.class);

  /** Domain of the error reasons: this application, not some infrastructure in between. */
  private static final String ERROR_DOMAIN = "chat-showcase";

  RpcFailure(ErrorCode code, String message) {
    this(code, message, List.of());
  }

  /**
   * Classifies a failure. Expected failures are results and aren't logged; an unexpected one is
   * logged here once and goes out as {@code INTERNAL} without details.
   *
   * @param requestId the request that failed, for the log entry of an unexpected failure
   */
  static RpcFailure of(Throwable failure, @Nullable String requestId) {
    return switch (failure) {
      case InvalidInputException invalid ->
          new RpcFailure(
              ErrorCode.of(invalid),
              ProtoMapper.describe(invalid.violations()),
              invalid.violations());
      case ChatException expected -> new RpcFailure(ErrorCode.of(expected), expected.getMessage());
      case SubscriberOverflowException _ ->
          new RpcFailure(ErrorCode.RESOURCE_EXHAUSTED, "Client fell too far behind");
      case AuthenticationException _ ->
          new RpcFailure(ErrorCode.UNAUTHENTICATED, "A valid access token is required");
      case AccessDeniedException _ -> new RpcFailure(ErrorCode.FORBIDDEN, "Access denied");
      default -> {
        log.atError().setCause(failure).addKeyValue("requestId", requestId).log("Unexpected error");
        yield new RpcFailure(ErrorCode.INTERNAL, "An unexpected error occurred");
      }
    };
  }

  /**
   * The failure as a {@code google.rpc.Status} following AIP-193: besides code and message it has a
   * {@code google.rpc.ErrorInfo} whose reason is the shared {@link ErrorCode}, and a {@code
   * google.rpc.RequestInfo} with the request ID. Invalid input also gets a {@code
   * google.rpc.BadRequest} that names the fields as the contract does.
   */
  Status toStatus(@Nullable String requestId) {
    var status =
        Status.newBuilder()
            .setCode(statusCode(code).getNumber())
            .setMessage(message)
            .addDetails(
                Any.pack(
                    ErrorInfo.newBuilder().setReason(code.name()).setDomain(ERROR_DOMAIN).build()));
    if (requestId != null) {
      status.addDetails(Any.pack(RequestInfo.newBuilder().setRequestId(requestId).build()));
    }
    if (!violations.isEmpty()) {
      var badRequest = BadRequest.newBuilder();
      for (var violation : violations) {
        badRequest
            .addFieldViolationsBuilder()
            .setField(ProtoMapper.fieldPath(violation.field()))
            .setDescription(violation.detail());
      }
      status.addDetails(Any.pack(badRequest.build()));
    }
    return status.build();
  }

  /** No default branch, so a new error code doesn't compile until it has a status code. */
  private static Code statusCode(ErrorCode code) {
    return switch (code) {
      case INVALID_ARGUMENT -> Code.INVALID_ARGUMENT;
      case UNAUTHENTICATED -> Code.UNAUTHENTICATED;
      case FORBIDDEN -> Code.PERMISSION_DENIED;
      case NOT_FOUND -> Code.NOT_FOUND;
      case CONFLICT -> Code.ALREADY_EXISTS;
      case RESOURCE_EXHAUSTED -> Code.RESOURCE_EXHAUSTED;
      case INTERNAL -> Code.INTERNAL;
    };
  }
}
