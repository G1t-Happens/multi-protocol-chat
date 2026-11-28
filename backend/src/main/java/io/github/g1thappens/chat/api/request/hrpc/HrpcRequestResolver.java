package io.github.g1thappens.chat.api.request.hrpc;

import com.google.protobuf.Message;
import io.github.g1thappens.chat.api.rpc.HrpcException;
import io.github.g1thappens.chat.api.rpc.HrpcMessageConverter;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Reads the request message of a unary hRPC call, i.e. a controller method argument that is a
 * Protobuf message. It registers itself with Spring MVC.
 *
 * <p>It replaces {@code @RequestBody}, which doesn't fit hRPC: Spring MVC rejects an empty body as
 * missing, although a message with only default values serializes to zero bytes, and it would pass
 * a body with another content type to any converter that claims it, like the one for JSON.
 *
 * <p>Everything the specification requires of a unary request is checked here; a request that falls
 * short is refused as {@code hrpc.http.bad-unary-request}.
 */
@Component
final class HrpcRequestResolver implements HandlerMethodArgumentResolver, WebMvcConfigurer {

  private final HrpcMessageConverter converter;

  HrpcRequestResolver(HrpcMessageConverter converter) {
    this.converter = converter;
  }

  @Override
  public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
    resolvers.add(this);
  }

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return Message.class.isAssignableFrom(parameter.getParameterType());
  }

  @Override
  public Message resolveArgument(
      MethodParameter parameter,
      @Nullable ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      @Nullable WebDataBinderFactory binderFactory) {
    var request =
        new ServletServerHttpRequest(
            Objects.requireNonNull(webRequest.getNativeRequest(HttpServletRequest.class)));
    var headers = request.getHeaders();
    if (!HttpMethod.POST.equals(request.getMethod())) {
      throw HrpcException.badUnaryRequest("A unary RPC is called with POST");
    }
    if (!hasHrpcContentType(headers)) {
      throw HrpcException.badUnaryRequest("Content-Type must be application/hrpc");
    }
    // clients should send the version, so a request without it still passes
    var version = headers.getFirst(HrpcMessageConverter.VERSION_HEADER);
    if (version != null && !version.equals(HrpcMessageConverter.VERSION)) {
      throw HrpcException.badUnaryRequest("Hrpc-Version must be " + HrpcMessageConverter.VERSION);
    }
    var type = parameter.getParameterType().asSubclass(Message.class);
    try {
      return converter.read(type, request);
    } catch (HttpMessageNotReadableException malformed) {
      throw HrpcException.badUnaryRequest(
          "The body must be a serialized " + type.getSimpleName() + " message");
    } catch (IOException unreadable) { // client went away or stalled while sending the body
      throw HrpcException.badUnaryRequest("The body could not be read");
    }
  }

  private static boolean hasHrpcContentType(HttpHeaders headers) {
    try {
      return HrpcMessageConverter.MEDIA_TYPE.equalsTypeAndSubtype(headers.getContentType());
    } catch (InvalidMediaTypeException unparseable) {
      return false;
    }
  }
}
