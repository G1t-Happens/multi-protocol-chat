package io.github.g1thappens.chat.api.stream;

import io.github.g1thappens.chat.service.RoomBroadcaster;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * Counts open room subscriptions per transport as {@code chat.streams.active{transport}}. A
 * bidirectional session counts once per joined room, not per connection. The same name also tags
 * the delivery spans of each subscription.
 */
@Component
public final class StreamMetrics {

  /** Transports that stream room events. */
  public enum Transport {
    SSE,
    WEBSOCKET,
    GRPC,
    HRPC,
    GRAPHQL;

    String tag() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  private final Map<Transport, AtomicInteger> active = new EnumMap<>(Transport.class);

  public StreamMetrics(MeterRegistry registry) {
    for (var transport : Transport.values()) {
      var subscriptions = new AtomicInteger(); // the gauge only holds a weak reference
      Gauge.builder("chat.streams.active", subscriptions, AtomicInteger::get)
          .description("Open room subscriptions")
          .tag("transport", transport.tag())
          .register(registry);
      active.put(transport, subscriptions);
    }
  }

  /**
   * Counts a room subscription from its start until it completes, fails or is cancelled, and passes
   * its transport on to the spans of its deliveries.
   */
  public <T> Flux<T> track(Flux<T> subscription, Transport transport) {
    var subscriptions = Objects.requireNonNull(active.get(transport)); // one per transport
    return subscription
        .doOnSubscribe(_ -> subscriptions.incrementAndGet())
        .doFinally(_ -> subscriptions.decrementAndGet())
        .contextWrite(RoomBroadcaster.transport(transport.tag()));
  }
}
