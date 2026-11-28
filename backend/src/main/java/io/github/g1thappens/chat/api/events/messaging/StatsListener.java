package io.github.g1thappens.chat.api.events.messaging;

import io.github.g1thappens.chat.service.RoomStatsService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Counts every posted message in the statistics of its room, once per event. Runs on Boot's
 * container factory: a failed event is retried twice and then moved to the dead letter queue by
 * {@link DeadLetterRecoverer}.
 */
@Component
class StatsListener {

  private final RoomStatsService stats;
  private final Counter counted;
  private final Counter duplicates;

  StatsListener(RoomStatsService stats, MeterRegistry meterRegistry) {
    this.stats = stats;
    this.counted = ConsumedEvents.counter(meterRegistry, AmqpTopology.STATS_QUEUE, "success");
    this.duplicates = ConsumedEvents.counter(meterRegistry, AmqpTopology.STATS_QUEUE, "duplicate");
  }

  // the ID names the listener in metrics, a generated one depends on the registration order
  @RabbitListener(id = AmqpTopology.STATS_QUEUE, queues = AmqpTopology.STATS_QUEUE)
  void onMessagePosted(CloudEvent event) {
    var data = event.data();
    if (stats.apply(event.id(), data.roomId(), data.createdAt())) {
      counted.increment();
    } else {
      duplicates.increment();
    }
  }
}
