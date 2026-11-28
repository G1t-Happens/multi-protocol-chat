package io.github.g1thappens.chat.api.trace;

import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;

/**
 * Keeps the ended spans of the latest traces in memory. Boot adds every {@code SpanProcessor} bean
 * to the tracer provider next to the batch processor of the exporters, so this one sees each
 * recorded span the moment it ends, without an exporter and its delay.
 *
 * <p>Only sampled spans are recorded. The sampler follows the parent, so a trace that a client
 * starts with a sampled {@code traceparent} is recorded completely, across RabbitMQ too.
 */
@Component
@ConditionalOnBooleanProperty("chat.traces.enabled")
class RecentTraces implements SpanProcessor {

  private static final int MAX_TRACES = 100;
  private static final int MAX_SPANS_PER_TRACE = 200;

  /** Spans of each trace by its ID, oldest trace first; guarded by {@code this}. */
  private final LinkedHashMap<String, List<SpanData>> traces = new LinkedHashMap<>();

  @Override
  public void onStart(Context parentContext, ReadWriteSpan span) {}

  @Override
  public boolean isStartRequired() {
    return false;
  }

  @Override
  public synchronized void onEnd(ReadableSpan span) {
    var traceId = span.getSpanContext().getTraceId();
    var spans = traces.get(traceId);
    if (spans == null) {
      spans = new ArrayList<>();
      traces.put(traceId, spans);
      if (traces.size() > MAX_TRACES) {
        traces.pollFirstEntry();
      }
    }
    if (spans.size() < MAX_SPANS_PER_TRACE) {
      spans.add(span.toSpanData());
    }
  }

  @Override
  public boolean isEndRequired() {
    return true;
  }

  /**
   * The ended spans of a trace in start order; empty while none has ended, and again once the trace
   * is among the oldest and got dropped.
   */
  synchronized List<SpanData> find(String traceId) {
    return traces.getOrDefault(traceId, List.of()).stream()
        .sorted(Comparator.comparingLong(SpanData::getStartEpochNanos))
        .toList();
  }
}
