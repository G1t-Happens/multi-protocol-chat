package io.github.g1thappens.chat.api.stream.hrpc;

import io.github.g1thappens.chat.api.RequestIds;
import io.github.g1thappens.chat.api.rpc.HrpcErrors;
import io.github.g1thappens.chat.api.rpc.HrpcException;
import java.io.IOException;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Only lets through what the specification requires of a streaming RPC handshake: a WebSocket
 * upgrade that offers the subprotocol {@code hrpc1}. Any other request to a streaming RPC, such as
 * a {@code POST}, is refused as {@code hrpc.http.bad-streaming-request}.
 *
 * <p>It also keeps the request ID of the handshake for the stream's errors, which happen long after
 * that request was answered.
 */
@Component
final class HrpcHandshakeInterceptor implements HandshakeInterceptor {

  /** {@code hrpc} plus the version of the specification. */
  static final String SUBPROTOCOL = "hrpc1";

  private static final String REQUEST_ID = HrpcHandshakeInterceptor.class.getName() + ".requestId";

  private final HrpcErrors errors;
  private final RequestIds requestIds;

  HrpcHandshakeInterceptor(HrpcErrors errors, RequestIds requestIds) {
    this.errors = errors;
    this.requestIds = requestIds;
  }

  /** The ID of the request that opened the connection. */
  static @Nullable String requestId(WebSocketSession session) {
    return (String) session.getAttributes().get(REQUEST_ID);
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler handler,
      Map<String, Object> attributes)
      throws IOException {
    if (!offersHrpc(request)) {
      var detail =
          "A streaming RPC is called with a WebSocket handshake that offers " + SUBPROTOCOL;
      errors.respond(response, HrpcException.badStreamingRequest(detail));
      return false;
    }
    var requestId = requestIds.current();
    if (requestId != null) {
      attributes.put(REQUEST_ID, requestId);
    }
    return true;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler handler,
      @Nullable Exception exception) {
    // nothing to do, the handler takes over
  }

  private static boolean offersHrpc(ServerHttpRequest request) {
    var headers = request.getHeaders();
    return HttpMethod.GET.equals(request.getMethod())
        && "websocket".equalsIgnoreCase(headers.getUpgrade())
        && headers
            .getValuesAsList(WebSocketHttpHeaders.SEC_WEBSOCKET_PROTOCOL)
            .contains(SUBPROTOCOL);
  }
}
