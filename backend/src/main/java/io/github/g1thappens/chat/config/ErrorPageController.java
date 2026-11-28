package io.github.g1thappens.chat.config;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Replaces Spring Boot's error controller, so that errors from the servlet container's error page
 * come in the format of the called API (see {@link ErrorResponses}) instead of Boot's own JSON.
 * They happen before any controller runs, e.g. when the Spring Security firewall rejects a path
 * with a semicolon or an encoded period.
 */
@Controller
final class ErrorPageController implements ErrorController {

  private final ErrorResponses responses;

  ErrorPageController(ErrorResponses responses) {
    this.responses = responses;
  }

  @RequestMapping("${spring.web.error.path:/error}") // same path as Boot's error page
  void error(HttpServletRequest request, HttpServletResponse response) throws IOException {
    var status = statusOf(request);
    var detail =
        status.is5xxServerError() ? "An unexpected error occurred" : "The request was rejected";
    responses.write(request, response, status, detail);
  }

  /** Status of the failure; without one, a client called the error page directly. */
  private static HttpStatusCode statusOf(HttpServletRequest request) {
    return request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer status
        ? HttpStatusCode.valueOf(status)
        : HttpStatus.NOT_FOUND;
  }
}
