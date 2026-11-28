package io.github.g1thappens.chat.api.events.messaging;

import java.util.List;
import java.util.stream.Stream;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The routes of the events, declared at startup: a topic exchange, a durable quorum queue per
 * consumer and for each queue a dead letter queue that collects the events its consumer gave up.
 *
 * <p>Quorum queues dead-letter at most once by default. With the strategy {@code at-least-once} the
 * broker keeps a rejected event until the dead letter queue confirmed it, which requires the
 * overflow behavior {@code reject-publish}.
 */
@Configuration(proxyBeanMethods = false)
class AmqpTopology {

  static final String EXCHANGE = "chat.events";
  static final String MESSAGE_POSTED = "message.posted";
  static final String STATS_QUEUE = "chat.stats";
  static final String WEBHOOKS_QUEUE = "chat.webhooks";

  private static final String DEAD_LETTER_EXCHANGE = "chat.events.dlx";

  @Bean
  Declarables eventTopology() {
    var events = new TopicExchange(EXCHANGE);
    var deadLetters = new DirectExchange(DEAD_LETTER_EXCHANGE);
    var exchanges = Stream.<Declarable>of(events, deadLetters);
    var queues =
        Stream.of(STATS_QUEUE, WEBHOOKS_QUEUE)
            .flatMap(queue -> consumerQueue(queue, events, deadLetters).stream());
    return new Declarables(Stream.concat(exchanges, queues).toList());
  }

  /** A consumer's queue, bound to the events, and its dead letter queue {@code <queue>.dlq}. */
  private static List<Declarable> consumerQueue(
      String name, TopicExchange events, DirectExchange deadLetters) {
    var queue =
        QueueBuilder.durable(name)
            .quorum()
            .deadLetterExchange(DEAD_LETTER_EXCHANGE)
            .deadLetterRoutingKey(name)
            .withArgument("x-dead-letter-strategy", "at-least-once")
            .overflow(QueueBuilder.Overflow.rejectPublish)
            .build();
    var deadLetterQueue = QueueBuilder.durable(name + ".dlq").quorum().build();
    return List.of(
        queue,
        BindingBuilder.bind(queue).to(events).with(MESSAGE_POSTED),
        deadLetterQueue,
        BindingBuilder.bind(deadLetterQueue).to(deadLetters).with(name));
  }
}
