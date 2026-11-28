package io.github.g1thappens.chat.api;

import io.micrometer.tracing.Tracer;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The request ID of error responses: the W3C trace ID of the current span, so a reported error
 * leads straight to the matching logs and traces.
 */
@Component
public final class RequestIds {

  private final Tracer tracer;

  public RequestIds(Tracer tracer) {
    this.tracer = tracer;
  }

  public @Nullable String current() {
    var span = tracer.currentSpan();
    return span == null ? null : span.context().traceId();
  }
}
