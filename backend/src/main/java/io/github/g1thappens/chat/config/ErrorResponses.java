package io.github.g1thappens.chat.config;

import io.github.g1thappens.chat.api.ProblemDetailsFactory;
import io.github.g1thappens.chat.api.rpc.HrpcErrors;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes errors that no controller handles in the format of the called API: hRPC errors below
 * {@code /chat.v1.}, problem details everywhere else. Used by {@link AuthErrorHandlers} for Spring
 * Security and by {@link ErrorPageController} for the servlet container.
 */
@Component
final class ErrorResponses {

  private static final PathPattern HRPC_PATHS =
      PathPatternParser.defaultInstance.parse("/chat.v1.*/**");

  private final ProblemDetailsFactory problems;
  private final HrpcErrors hrpcErrors;
  private final JsonMapper jsonMapper;

  ErrorResponses(ProblemDetailsFactory problems, HrpcErrors hrpcErrors, JsonMapper jsonMapper) {
    this.problems = problems;
    this.hrpcErrors = hrpcErrors;
    this.jsonMapper = jsonMapper;
  }

  /**
   * Answers the request with the status and an error in the format of its API.
   *
   * @param detail what went wrong, in English and without internals
   */
  void write(
      HttpServletRequest request,
      HttpServletResponse response,
      HttpStatusCode status,
      String detail)
      throws IOException {
    // on the container's error page, the request carries the path that failed
    var uri =
        request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String failed
            ? failed
            : request.getRequestURI();
    var path = PathContainer.parsePath(uri.substring(request.getContextPath().length()));
    if (HRPC_PATHS.matches(path)) {
      hrpcErrors.respond(new ServletServerHttpResponse(response), status, detail);
      return;
    }
    var problem = problems.create(status.value(), detail);
    problem.setInstance(URI.create(uri));
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    jsonMapper.writeValue(response.getOutputStream(), problem);
  }
}
