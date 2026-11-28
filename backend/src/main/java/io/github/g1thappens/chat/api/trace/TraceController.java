package io.github.g1thappens.chat.api.trace;

import jakarta.validation.constraints.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the recent traces to signed-in users. Anyone who knows the ID of a trace can read it, so
 * the endpoint only exists for local development. Its path is outside {@code /api} because it's a
 * tool, not part of the API, and the OpenAPI document leaves it out.
 */
@RestController
@ConditionalOnBooleanProperty("chat.traces.enabled")
class TraceController {

  /** A W3C trace ID. */
  private static final String TRACE_ID = "[0-9a-f]{32}";

  private static final String NOT_A_TRACE_ID = "must be 32 lowercase hex digits";

  private final RecentTraces traces;

  TraceController(RecentTraces traces) {
    this.traces = traces;
  }

  /** A trace whose spans haven't ended yet is still unknown and has no spans. */
  @GetMapping("/dev/traces/{traceId}")
  TraceResponse trace(
      @PathVariable @Pattern(regexp = TRACE_ID, message = NOT_A_TRACE_ID) String traceId) {
    return TraceResponse.of(traceId, traces.find(traceId));
  }
}
