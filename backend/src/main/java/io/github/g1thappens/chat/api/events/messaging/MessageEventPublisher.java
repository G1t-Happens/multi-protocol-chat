package io.github.g1thappens.chat.api.events.messaging;

import io.github.g1thappens.chat.service.model.MessagePosted;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes every stored message as a CloudEvent {@code message.posted}, after the commit and
 * without the request waiting for the broker.
 *
 * <p>The broker confirms or rejects each event and returns it if no queue takes it. These answers
 * come later and are counted as {@code chat.events.published{outcome}}. A crash between commit and
 * publish loses the event; an outbox would close that gap, at the cost of another table and a
 * relay.
 */
@Component
class MessageEventPublisher implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(MessageEventPublisher.class);

  /** How long the shutdown waits for running publishes, longer than a connection attempt. */
  private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(5);

  private final RabbitTemplate rabbit;
  private final JsonMapper jsonMapper;
  private final Counter acknowledged;
  private final Counter rejected;
  private final Counter returned;
  private final Counter failed;

  /**
   * Publishes on its own virtual threads, so a request never waits for the broker, not even for an
   * unreachable one or one whose host name doesn't resolve. The threads continue the request's
   * trace, so the consumers log under its trace ID. Not a bean: as an {@code Executor} it would
   * replace Boot's task executor.
   */
  private final SimpleAsyncTaskExecutor publishing =
      new SimpleAsyncTaskExecutor("event-publisher-");

  MessageEventPublisher(RabbitTemplate rabbit, JsonMapper jsonMapper, MeterRegistry registry) {
    this.rabbit = rabbit;
    this.jsonMapper = jsonMapper;
    this.acknowledged = publishedCounter(registry, "ack");
    this.rejected = publishedCounter(registry, "nack");
    this.returned = publishedCounter(registry, "returned");
    this.failed = publishedCounter(registry, "error");
    publishing.setVirtualThreads(true);
    publishing.setTaskDecorator(new ContextPropagatingTaskDecorator());
    publishing.setTaskTerminationTimeout(SHUTDOWN_WAIT.toMillis());
  }

  /** Runs after the commit, so only stored messages become events. */
  @TransactionalEventListener
  void publish(MessagePosted posted) {
    var event = CloudEvent.messagePosted(posted.eventId(), posted.message());
    publishing.execute(() -> send(event));
  }

  /** Waits for running publishes; the template is still open since it's a dependency. */
  @Override
  public void destroy() {
    publishing.close();
  }

  private void send(CloudEvent event) {
    var correlation = new CorrelationData(event.id().toString());
    // the future from whenComplete only repeats the outcome, which count() handles
    var _ =
        correlation
            .getFuture()
            .whenComplete((confirm, failure) -> count(event.id(), correlation, confirm, failure));
    try {
      rabbit.send(
          AmqpTopology.EXCHANGE, AmqpTopology.MESSAGE_POSTED, toMessage(event), correlation);
    } catch (AmqpException failure) {
      // counted like a failed confirm, in one place, even if the broker answers after all
      correlation.getFuture().completeExceptionally(failure);
    }
  }

  /**
   * The AMQP form of a CloudEvent in structured mode: the JSON document as body, plus the event's
   * ID and type as properties, so recoverers and tools don't need to parse the body.
   */
  private Message toMessage(CloudEvent event) {
    return MessageBuilder.withBody(jsonMapper.writeValueAsBytes(event))
        .setContentType(CloudEvent.CONTENT_TYPE)
        .setMessageId(event.id().toString())
        .setType(event.type())
        .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
        .build();
  }

  /** Runs once the outcome is known, on an AMQP client thread, so it must never block. */
  private void count(
      UUID eventId,
      CorrelationData correlation,
      CorrelationData.@Nullable Confirm confirm,
      @Nullable Throwable failure) {
    if (failure != null || confirm == null) {
      failed.increment();
      log.atWarn()
          .addKeyValue("eventId", eventId)
          .addKeyValue("error", failure == null ? null : failure.getMessage())
          .log("Event was not published");
    } else if (!confirm.ack()) {
      rejected.increment();
      log.atWarn()
          .addKeyValue("eventId", eventId)
          .addKeyValue("reason", confirm.reason())
          .log("Broker rejected the event");
    } else if (correlation.getReturned() != null) {
      returned.increment();
      log.atWarn().addKeyValue("eventId", eventId).log("No queue took the event");
    } else {
      acknowledged.increment();
    }
  }

  private static Counter publishedCounter(MeterRegistry registry, String outcome) {
    return Counter.builder("chat.events.published")
        .description("Events published to RabbitMQ, by the answer of the broker")
        .tag("outcome", outcome)
        .register(registry);
  }
}
