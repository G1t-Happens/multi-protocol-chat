package io.github.g1thappens.chat.config;

import io.github.g1thappens.chat.service.StreamTickets;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Takes the access token from the {@code Authorization} header or, on stream paths only, from a
 * one-time {@code ?ticket=}. A redeemed token goes through the same validation as any other.
 */
final class StreamTicketBearerTokenResolver implements BearerTokenResolver {

  private static final RequestMatcher STREAM_PATHS =
      new OrRequestMatcher(
          PathPatternRequestMatcher.pathPattern(HttpMethod.GET, "/api/v1/rooms/*/stream"),
          PathPatternRequestMatcher.pathPattern(HttpMethod.GET, "/ws/v1/chat"),
          PathPatternRequestMatcher.pathPattern(HttpMethod.GET, "/chat.v1.ChatStreamService/*"));

  private final BearerTokenResolver header = new DefaultBearerTokenResolver();
  private final StreamTickets tickets;

  StreamTicketBearerTokenResolver(StreamTickets tickets) {
    this.tickets = tickets;
  }

  @Override
  public @Nullable String resolve(HttpServletRequest request) {
    var token = header.resolve(request);
    if (token != null || !STREAM_PATHS.matches(request)) {
      return token;
    }
    var ticket = request.getParameter("ticket");
    if (ticket == null) {
      return null;
    }
    return tickets
        .redeem(ticket)
        .orElseThrow(
            () -> new InvalidBearerTokenException("Stream ticket is invalid, expired or used"));
  }
}
