package io.github.g1thappens.chat.contract;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.rpc.BadRequest;
import com.google.rpc.ErrorInfo;
import com.google.rpc.RequestInfo;
import io.github.g1thappens.chat.api.proto.hrpc.HrpcProto;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.grpc.Status;
import io.grpc.protobuf.StatusProto;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakeException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.ResponseError;
import tools.jackson.databind.json.JsonMapper;

/** An error response of any protocol, translated into the shared error codes. */
final class ProtocolError extends RuntimeException {

  private final String code;
  private final @Nullable String requestId;
  private final List<String> fields;
  private final String response;

  /**
   * An error with a shared error code.
   *
   * @param fields the invalid fields named by the error, if any
   * @param response the raw error as received, to check that no internals leak
   */
  ProtocolError(String code, @Nullable String requestId, List<String> fields, String response) {
    super(code + ": " + response);
    this.code = code;
    this.requestId = requestId;
    this.fields = List.copyOf(fields);
    this.response = response;
  }

  /** An error that arrived as RFC 9457 problem details, as REST and the SSE handshake send it. */
  static ProtocolError fromProblemDetails(String body) {
    var problem = JsonMapper.shared().readValue(body, Problem.class);
    var fields =
        problem.errors() == null
            ? List.<String>of()
            : problem.errors().stream().map(FieldViolation::field).toList();
    return new ProtocolError(problem.code(), problem.requestId(), fields, body);
  }

  /**
   * An error that came as a gRPC status with AIP-193 details. The code comes from the status, as
   * every gRPC client reads it, and the reason of the {@code ErrorInfo} has to say the same.
   */
  static ProtocolError fromGrpcStatus(Throwable failure) {
    var status = StatusProto.fromThrowable(failure);
    if (status == null) {
      return new ProtocolError("internal", null, List.of(), String.valueOf(failure));
    }
    var code =
        switch (Status.fromCodeValue(status.getCode()).getCode()) {
          case INVALID_ARGUMENT -> "invalid_argument";
          case UNAUTHENTICATED -> "unauthenticated";
          case PERMISSION_DENIED -> "forbidden";
          case NOT_FOUND -> "not_found";
          case ALREADY_EXISTS -> "conflict";
          case RESOURCE_EXHAUSTED -> "resource_exhausted";
          default -> "internal";
        };
    return fromStatus(code, status.getMessage(), status);
  }

  /**
   * An error that came as an {@code hrpc.v1.Error}. Its identifier is the code, unless the hRPC
   * specification has its own identifier for the error. Its details are the status that gRPC sends,
   * whose {@code ErrorInfo} has to name the same code.
   */
  static ProtocolError fromHrpcError(HrpcProto.Error error) {
    var code =
        switch (error.getIdentifier()) {
          case "hrpc.internal-server-error" -> "internal";
          case "hrpc.not-found" -> "not_found";
          case "hrpc.http.bad-unary-request", "hrpc.http.bad-streaming-request" ->
              "invalid_argument";
          default -> error.getIdentifier();
        };
    try {
      var status = com.google.rpc.Status.parseFrom(error.getDetails());
      return fromStatus(code, error.getIdentifier() + ": " + error.getHumanMessage(), status);
    } catch (InvalidProtocolBufferException malformed) {
      throw new UncheckedIOException(malformed);
    }
  }

  /**
   * An error among the errors of a GraphQL response. Its extensions carry the code, the request ID
   * and the invalid fields.
   */
  static ProtocolError fromGraphQlErrors(List<ResponseError> errors) {
    var extensions = errors.getFirst().getExtensions();
    var response = String.valueOf(errors);
    if (!(extensions.get("code") instanceof String code)) {
      throw new AssertionError("GraphQL error without a code: " + response);
    }
    var fields =
        extensions.get("errors") instanceof List<?> violations
            ? violations.stream().map(violation -> ((Map<?, ?>) violation).get("field")).toList()
            : List.of();
    return new ProtocolError(
        code,
        (String) extensions.get("requestId"),
        fields.stream().map(String::valueOf).toList(),
        response);
  }

  /** A WebSocket handshake the server refused; such a client only gets the HTTP status. */
  static ProtocolError fromRejectedHandshake(WebSocketClientHandshakeException exception) {
    var response = exception.response();
    var status = response == null ? 500 : response.status().code();
    var code =
        switch (status) {
          case 401 -> "unauthenticated";
          case 403 -> "forbidden";
          case 404 -> "not_found";
          default -> status < 500 ? "invalid_argument" : "internal";
        };
    return new ProtocolError(code, null, List.of(), String.valueOf(exception.getMessage()));
  }

  String code() {
    return code;
  }

  @Nullable String requestId() {
    return requestId;
  }

  List<String> fields() {
    return fields;
  }

  String response() {
    return response;
  }

  /**
   * An error from a {@code google.rpc.Status}, whose {@code ErrorInfo} has to name the same code.
   *
   * @param summary what the protocol says about the error outside of the status details
   */
  private static ProtocolError fromStatus(
      String code, String summary, com.google.rpc.Status status) {
    var errorInfo = detail(status, ErrorInfo.class);
    var requestInfo = detail(status, RequestInfo.class);
    var badRequest = detail(status, BadRequest.class);
    var response =
        Stream.of(summary, errorInfo, requestInfo, badRequest)
            .filter(Objects::nonNull)
            .map(String::valueOf)
            .collect(Collectors.joining("\n"));
    if (errorInfo == null || !errorInfo.getReason().equalsIgnoreCase(code)) {
      throw new AssertionError(
          "Error %s without a matching ErrorInfo: %s".formatted(code, response));
    }
    return new ProtocolError(
        code,
        requestInfo == null ? null : requestInfo.getRequestId(),
        badRequest == null
            ? List.of()
            : badRequest.getFieldViolationsList().stream()
                .map(BadRequest.FieldViolation::getField)
                .toList(),
        response);
  }

  private static <T extends Message> @Nullable T detail(
      com.google.rpc.Status status, Class<T> type) {
    try {
      for (var detail : status.getDetailsList()) {
        if (detail.is(type)) {
          return detail.unpack(type);
        }
      }
      return null;
    } catch (InvalidProtocolBufferException malformed) {
      throw new UncheckedIOException(malformed);
    }
  }

  private record Problem(
      String code, @Nullable String requestId, @Nullable List<FieldViolation> errors) {}
}
