package io.github.g1thappens.chat.api.events.messaging;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.stereotype.Component;

/**
 * Gives up an event whose processing failed for good: logs it once with its cause, counts it and
 * rejects it, so the broker moves it to the dead letter queue of its queue. Boot runs it after the
 * last retry of the listeners on its container factory; the webhooks delegate to it.
 *
 * <p>A retry interrupted by the shutdown is no failure: the event goes back to the broker, which
 * delivers it again after the restart.
 *
 * <p>Neither body nor headers are logged, since the body contains the text of a message. The
 * message ID is the ID of the event.
 */
@Component
final class DeadLetterRecoverer implements MessageRecoverer {

  private static final Logger log = LoggerFactory.getLogger(DeadLetterRecoverer.class);

  private final MeterRegistry registry;

  DeadLetterRecoverer(MeterRegistry registry) {
    this.registry = registry;
    for (var queue : new String[] {AmqpTopology.STATS_QUEUE, AmqpTopology.WEBHOOKS_QUEUE}) {
      ConsumedEvents.counter(registry, queue, "error"); // visible before the first error
    }
  }

  @Override
  public void recover(Message message, Throwable cause) {
    if (stopping()) {
      throw handBack(message, cause);
    }
    var properties = message.getMessageProperties();
    log.atError()
        .setCause(cause)
        .addKeyValue("queue", properties.getConsumerQueue())
        .addKeyValue("eventId", properties.getMessageId())
        .log("Event moved to the dead letter queue");
    throw rejection(message, cause);
  }

  /** Counts the event and returns the exception that moves it, for callers that logged it. */
  AmqpRejectAndDontRequeueException rejection(Message message, Throwable cause) {
    var queue =
        Objects.requireNonNull(
            message.getMessageProperties().getConsumerQueue(),
            "a consumed message names its queue");
    ConsumedEvents.counter(registry, queue, "error").increment();
    return new AmqpRejectAndDontRequeueException("Moved to the dead letter queue", cause);
  }

  /**
   * Whether the application is stopping. A consumer that is still retrying when the container's
   * shutdown timeout ends gets interrupted, and the retry, interrupted in its backoff, ends with
   * the interrupt flag set.
   */
  static boolean stopping() {
    return Thread.currentThread().isInterrupted();
  }

  /** Returns the exception that hands the event back to the broker unprocessed. */
  ImmediateRequeueAmqpException handBack(Message message, Throwable cause) {
    var properties = message.getMessageProperties();
    log.atInfo()
        .addKeyValue("queue", properties.getConsumerQueue())
        .addKeyValue("eventId", properties.getMessageId())
        .log("Event handed back to the broker, since the application is stopping");
    return new ImmediateRequeueAmqpException("Interrupted by the shutdown", cause);
  }
}
