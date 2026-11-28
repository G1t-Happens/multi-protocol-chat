package io.github.g1thappens.chat.config;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Writes 401 and 403 from the filter chain in the error format of the called API (see {@link
 * ErrorResponses}). Spring Security's bearer token handlers set the status and the RFC 6750 {@code
 * WWW-Authenticate} header, this class only adds the body.
 */
final class AuthErrorHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

  private final AuthenticationEntryPoint bearerEntryPoint =
      new BearerTokenAuthenticationEntryPoint();
  private final AccessDeniedHandler bearerAccessDeniedHandler =
      new BearerTokenAccessDeniedHandler();
  private final ErrorResponses responses;

  AuthErrorHandlers(ErrorResponses responses) {
    this.responses = responses;
  }

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
      throws IOException, ServletException {
    bearerEntryPoint.commence(request, response, exception);
    responses.write(
        request,
        response,
        HttpStatusCode.valueOf(response.getStatus()),
        "A valid access token is required");
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
      throws IOException, ServletException {
    bearerAccessDeniedHandler.handle(request, response, exception);
    responses.write(
        request, response, HttpStatusCode.valueOf(response.getStatus()), "Access denied");
  }
}
