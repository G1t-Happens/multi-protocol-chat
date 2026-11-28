package io.github.g1thappens.chat.api.request.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.AbortExecutionException;
import graphql.schema.DataFetchingEnvironment;
import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.api.RequestIds;
import io.github.g1thappens.chat.service.model.ChatException;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;

/**
 * Turns exceptions into GraphQL errors, for request fields and subscription streams alike.
 *
 * <p>Errors are classified by Spring for GraphQL's {@link ErrorType}. The extensions carry the
 * shared error code as {@code code}, the request ID as {@code requestId} and, for invalid input,
 * the fields as {@code errors}. Expected failures are results and aren't logged; unexpected ones
 * are logged here once and go out without any detail.
 *
 * <p>Runs before all other resolvers, so that Boot's resolver for security exceptions never changes
 * the form of an error.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
final class GraphQlExceptionResolver extends DataFetcherExceptionResolverAdapter {

  private static final Logger log = LoggerFactory.getLogger(GraphQlExceptionResolver.class);

  private final RequestIds requestIds;

  GraphQlExceptionResolver(RequestIds requestIds) {
    this.requestIds = requestIds;
    setThreadLocalContextAware(true); // the request ID lives in the thread's tracing context
  }

  @Override
  protected GraphQLError resolveToSingleError(
      Throwable exception, DataFetchingEnvironment environment) {
    return resolve(exception, GraphqlErrorBuilder.newError(environment));
  }

  /** The error that ends a failed subscription stream; it belongs to no field. */
  GraphQLError resolveStreamFailure(Throwable exception) {
    return resolve(exception, GraphqlErrorBuilder.newError());
  }

  private GraphQLError resolve(Throwable exception, GraphqlErrorBuilder<?> error) {
    return switch (exception) {
      case InvalidInputException invalid -> invalidInput(error, invalid.violations());
      case ChatException expected ->
          error(error, ErrorCode.of(expected), expected.getMessage(), List.of());
      case SubscriberOverflowException _ ->
          error(error, ErrorCode.RESOURCE_EXHAUSTED, "Client fell too far behind", List.of());
      // the client is gone and Spring for GraphQL cancelled what was still running for it. Nobody
      // reads this error, and clients must not be able to fill the log at will
      case AbortExecutionException cancelled -> cancelled;
      default -> {
        log.atError()
            .setCause(exception)
            .addKeyValue("requestId", requestIds.current())
            .log("Unexpected error");
        yield error(error, ErrorCode.INTERNAL, "An unexpected error occurred", List.of());
      }
    };
  }

  /**
   * Invalid input named as in the schema: the service layer says {@code limit must be between 1 and
   * 100}, a GraphQL client reads {@code first must be between 1 and 100}.
   */
  private GraphQLError invalidInput(GraphqlErrorBuilder<?> error, List<FieldViolation> violations) {
    var named =
        violations.stream()
            .map(violation -> new FieldViolation(argument(violation.field()), violation.detail()))
            .toList();
    var message =
        named.stream()
            .map(violation -> violation.field() + " " + violation.detail())
            .collect(Collectors.joining("; "));
    return error(error, ErrorCode.INVALID_ARGUMENT, message, named);
  }

  private GraphQLError error(
      GraphqlErrorBuilder<?> error,
      ErrorCode code,
      String message,
      List<FieldViolation> violations) {
    var extensions = new LinkedHashMap<String, Object>();
    extensions.put("code", code.value());
    var requestId = requestIds.current();
    if (requestId != null) {
      extensions.put("requestId", requestId);
    }
    if (!violations.isEmpty()) {
      extensions.put("errors", violations);
    }
    return error.errorType(errorType(code)).message(message).extensions(extensions).build();
  }

  /** No default branch, so a new error code doesn't compile until it has an error type. */
  private static ErrorType errorType(ErrorCode code) {
    return switch (code) {
      case INVALID_ARGUMENT, CONFLICT, RESOURCE_EXHAUSTED -> ErrorType.BAD_REQUEST;
      case UNAUTHENTICATED -> ErrorType.UNAUTHORIZED;
      case FORBIDDEN -> ErrorType.FORBIDDEN;
      case NOT_FOUND -> ErrorType.NOT_FOUND;
      case INTERNAL -> ErrorType.INTERNAL_ERROR;
    };
  }

  /** The schema argument behind a field of the service layer. */
  private static String argument(String field) {
    return switch (field) {
      case "limit" -> "first";
      case "cursor" -> "after";
      default -> field;
    };
  }
}
