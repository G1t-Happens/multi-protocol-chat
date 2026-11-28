package io.github.g1thappens.chat.api.request.hrpc;

import io.github.g1thappens.chat.api.rpc.HrpcErrors;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * Answers every exception of a unary hRPC call as an hRPC error: chat failures, requests that hRPC
 * itself refuses, and everything unexpected.
 *
 * <p>Applies to the hRPC controller only and comes first there; otherwise the REST handler would
 * answer the same exceptions with problem details.
 */
@ControllerAdvice(assignableTypes = HrpcChatController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
final class HrpcExceptionHandler {

  private final HrpcErrors errors;

  HrpcExceptionHandler(HrpcErrors errors) {
    this.errors = errors;
  }

  @ExceptionHandler
  void handleException(Exception exception, HttpServletResponse response) throws IOException {
    errors.respond(new ServletServerHttpResponse(response), exception);
  }
}
