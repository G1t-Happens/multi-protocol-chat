package io.github.g1thappens.chat.api.events.messaging;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * The metric {@code chat.events.consumed}: events whose processing is done, by queue and outcome.
 */
final class ConsumedEvents {

  private ConsumedEvents() {}

  /**
   * The counter for one queue and outcome.
   *
   * @param outcome {@code success}, {@code duplicate} for an event applied before, or {@code error}
   *     for an event moved to the dead letter queue
   */
  static Counter counter(MeterRegistry registry, String queue, String outcome) {
    return Counter.builder("chat.events.consumed")
        .description("Events whose processing ended, by queue and outcome")
        .tag("queue", queue)
        .tag("outcome", outcome)
        .register(registry);
  }
}
