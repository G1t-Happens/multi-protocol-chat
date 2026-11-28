package io.github.g1thappens.chat.api;

import io.github.g1thappens.chat.service.model.FieldViolation;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

/**
 * Creates RFC 9457 problem details with the error codes of the API.
 *
 * <p>Besides the standard members every problem has {@code code} (an {@link ErrorCode} value) and
 * {@code requestId}, invalid input also {@code errors}. {@code type} stays {@code about:blank}
 * because {@code code} carries the meaning.
 */
@Component
public final class ProblemDetailsFactory {

  private final RequestIds requestIds;

  public ProblemDetailsFactory(RequestIds requestIds) {
    this.requestIds = requestIds;
  }

  public ProblemDetail create(ErrorCode code, String detail) {
    return create(code, detail, List.of());
  }

  public ProblemDetail create(ErrorCode code, String detail, List<FieldViolation> violations) {
    var problem = ProblemDetail.forStatusAndDetail(statusOf(code), detail);
    addMembers(problem, code, violations);
    return problem;
  }

  /** A problem for a status that the framework chose, e.g. 405 or 401. */
  public ProblemDetail create(int status, String detail) {
    var problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
    return complete(problem);
  }

  /** Adds the API members to a problem created by the framework, unless it has them already. */
  public ProblemDetail complete(ProblemDetail problem) {
    var members = problem.getProperties();
    if (members == null || !members.containsKey("code")) {
      addMembers(problem, codeOf(problem.getStatus()), List.of());
    }
    return problem;
  }

  private void addMembers(ProblemDetail problem, ErrorCode code, List<FieldViolation> violations) {
    problem.setProperty("code", code.value());
    var requestId = requestIds.current();
    if (requestId != null) {
      problem.setProperty("requestId", requestId);
    }
    if (!violations.isEmpty()) {
      problem.setProperty("errors", violations);
    }
  }

  public static HttpStatus statusOf(ErrorCode code) {
    return switch (code) {
      case INVALID_ARGUMENT -> HttpStatus.BAD_REQUEST;
      case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
      case FORBIDDEN -> HttpStatus.FORBIDDEN;
      case NOT_FOUND -> HttpStatus.NOT_FOUND;
      case CONFLICT -> HttpStatus.CONFLICT;
      case RESOURCE_EXHAUSTED -> HttpStatus.CONTENT_TOO_LARGE;
      case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
    };
  }

  /**
   * The error code for a status chosen by the framework or the servlet container: the one that
   * {@link #statusOf} maps to it, otherwise {@code invalid_argument} for 4xx and {@code internal}
   * for 5xx.
   */
  public static ErrorCode codeOf(int status) {
    return switch (status) {
      case 401 -> ErrorCode.UNAUTHENTICATED;
      case 403 -> ErrorCode.FORBIDDEN;
      case 404 -> ErrorCode.NOT_FOUND;
      case 409 -> ErrorCode.CONFLICT;
      case 413 -> ErrorCode.RESOURCE_EXHAUSTED;
      default -> status < 500 ? ErrorCode.INVALID_ARGUMENT : ErrorCode.INTERNAL;
    };
  }
}
