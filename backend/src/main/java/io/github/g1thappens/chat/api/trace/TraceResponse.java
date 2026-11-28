package io.github.g1thappens.chat.api.trace;

import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

/**
 * The spans of a trace that have ended so far, in the order of their start.
 *
 * @param traceId the W3C trace ID, 32 lowercase hex digits
 */
record TraceResponse(String traceId, List<Span> spans) {

  static TraceResponse of(String traceId, List<SpanData> spans) {
    return new TraceResponse(traceId, spans.stream().map(Span::of).toList());
  }

  /**
   * One span. Times are in microseconds, the start since the Unix epoch, which still fits exactly
   * in a JavaScript number.
   *
   * @param parentSpanId the span that started this one, possibly in another process like the
   *     browser; {@code null} for the root of a trace
   * @param kind {@code server}, {@code client}, {@code producer}, {@code consumer} or {@code
   *     internal}
   * @param status {@code unset}, {@code ok} or {@code error}
   * @param error the description of an error status
   * @param attributes the attributes as text, sorted by name
   */
  record Span(
      String spanId,
      @Nullable String parentSpanId,
      String name,
      String kind,
      long startMicros,
      long durationMicros,
      String status,
      @Nullable String error,
      Map<String, String> attributes) {

    static Span of(SpanData span) {
      var attributes = new TreeMap<String, String>();
      span.getAttributes().forEach((key, value) -> attributes.put(key.getKey(), value.toString()));
      var status = span.getStatus();
      return new Span(
          span.getSpanId(),
          span.getParentSpanContext().isValid() ? span.getParentSpanId() : null,
          span.getName(),
          lowerCase(span.getKind()),
          TimeUnit.NANOSECONDS.toMicros(span.getStartEpochNanos()),
          TimeUnit.NANOSECONDS.toMicros(span.getEndEpochNanos() - span.getStartEpochNanos()),
          lowerCase(status.getStatusCode()),
          status.getStatusCode() == StatusCode.ERROR ? status.getDescription() : null,
          attributes);
    }

    private static String lowerCase(Enum<?> value) {
      return value.name().toLowerCase(Locale.ROOT);
    }
  }
}
