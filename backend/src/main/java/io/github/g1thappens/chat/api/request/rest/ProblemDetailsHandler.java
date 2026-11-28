package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.api.ProblemDetailsFactory;
import io.github.g1thappens.chat.service.model.ChatException;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.InvalidSignatureException;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.exc.StreamConstraintsException;

/**
 * Turns exceptions into REST responses, in this one place: problem details with {@code code},
 * {@code requestId} and, for invalid input, {@code errors}. Also covers Spring MVC's own errors,
 * such as 405 or an unknown path.
 */
@RestControllerAdvice
class ProblemDetailsHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ProblemDetailsHandler.class);

  private final ProblemDetailsFactory problems;

  ProblemDetailsHandler(ProblemDetailsFactory problems) {
    this.problems = problems;
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handleChatException(ChatException exception) {
    var violations =
        exception instanceof InvalidInputException invalid
            ? invalid.violations()
            : List.<FieldViolation>of();
    return respond(problems.create(ErrorCode.of(exception), exception.getMessage(), violations));
  }

  /** A failed login. Requests without a valid access token never reach a controller. */
  @ExceptionHandler
  ResponseEntity<ProblemDetail> handleAuthenticationException(AuthenticationException exception) {
    var problem = problems.create(ErrorCode.UNAUTHENTICATED, "Invalid username or password");
    return ResponseEntity.status(problem.getStatus())
        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        .body(problem);
  }

  /**
   * A login whose credentials couldn't be checked, e.g. because the database is down. Spring
   * Security reports it as a failed authentication, but the credentials may be fine, so it's an
   * unexpected error and not a wrong password.
   */
  @ExceptionHandler
  ResponseEntity<ProblemDetail> handleAuthenticationServiceException(
      AuthenticationServiceException exception) {
    return handleUnexpectedException(exception);
  }

  /**
   * A request to an incoming hook whose signature doesn't prove the secret. Every 401 needs a
   * challenge (RFC 9110), and this one names the missing signature, since a bearer token wouldn't
   * help.
   */
  @ExceptionHandler
  ResponseEntity<ProblemDetail> handleInvalidSignature(InvalidSignatureException exception) {
    var problem = problems.create(ErrorCode.of(exception), exception.getMessage());
    return ResponseEntity.status(problem.getStatus())
        .header(HttpHeaders.WWW_AUTHENTICATE, "Webhook-Signature")
        .body(problem);
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handleUnexpectedException(Exception exception) {
    log.error("Unexpected error", exception);
    return respond(problems.create(ErrorCode.INTERNAL, "An unexpected error occurred"));
  }

  @Override
  protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    var violations =
        exception.getBindingResult().getFieldErrors().stream()
            .map(error -> new FieldViolation(error.getField(), detailOf(error)))
            .toList();
    return invalidInput(exception, violations, headers, request);
  }

  @Override
  protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    var violations =
        exception.getParameterValidationResults().stream()
            .flatMap(result ->
                result.getResolvableErrors().stream()
                    .map(error ->
                        new FieldViolation(
                            // Spring bound the request parameter by exactly this name
                            Objects.requireNonNull(result.getMethodParameter().getParameterName()),
                            detailOf(error))))
            .toList();
    return invalidInput(exception, violations, headers, request);
  }

  @Override
  protected @Nullable ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    if (exception instanceof MethodArgumentTypeMismatchException mismatch) {
      var violation = new FieldViolation(mismatch.getName(), "has an invalid format");
      return invalidInput(exception, List.of(violation), headers, request);
    }
    return super.handleTypeMismatch(exception, headers, status, request);
  }

  @Override
  protected @Nullable ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    if (exceedsReadConstraints(exception)) {
      var problem =
          problems.create(ErrorCode.RESOURCE_EXHAUSTED, "Request body exceeds the size limits");
      return handleExceptionInternal(
          exception, problem, headers, HttpStatus.CONTENT_TOO_LARGE, request);
    }
    return super.handleHttpMessageNotReadable(exception, headers, status, request);
  }

  /** Adds the API members to every problem that Spring MVC creates. */
  @Override
  protected ResponseEntity<Object> createResponseEntity(
      @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
    if (body instanceof ProblemDetail problem) {
      problems.complete(problem);
    }
    return super.createResponseEntity(body, headers, statusCode, request);
  }

  private @Nullable ResponseEntity<Object> invalidInput(
      Exception exception,
      List<FieldViolation> violations,
      HttpHeaders headers,
      WebRequest request) {
    var problem = problems.create(ErrorCode.INVALID_ARGUMENT, "Invalid input", violations);
    return handleExceptionInternal(exception, problem, headers, HttpStatus.BAD_REQUEST, request);
  }

  private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
    return ResponseEntity.status(problem.getStatus()).body(problem);
  }

  private static String detailOf(MessageSourceResolvable error) {
    return Objects.requireNonNullElse(error.getDefaultMessage(), "is invalid");
  }

  /** Jackson enforces the size limits of a JSON body while parsing. */
  private static boolean exceedsReadConstraints(Throwable exception) {
    for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
      if (cause instanceof StreamConstraintsException) {
        return true;
      }
    }
    return false;
  }
}
