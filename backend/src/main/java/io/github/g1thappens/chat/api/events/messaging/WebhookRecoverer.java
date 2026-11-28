package io.github.g1thappens.chat.api.events.messaging;

import io.github.g1thappens.chat.service.WebhookDispatcher;
import io.github.g1thappens.chat.service.model.WebhookRetryException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.core.NestedExceptionUtils;

/**
 * Ends the delivery of an event once its retries are used up: the deliveries that are still pending
 * fail, which counts against their webhooks, and the event moves to the dead letter queue.
 *
 * <p>Receivers that kept failing are an expected outcome and get logged without a stack trace, the
 * delivery log shows each attempt. Any other failure is logged as unexpected. A retry interrupted
 * by the shutdown gives up nothing: the deliveries stay pending and the event goes back to the
 * broker.
 *
 * <p>Not a bean on purpose: Boot would apply a {@link MessageRecoverer} bean to every listener of
 * its container factory.
 */
final class WebhookRecoverer implements MessageRecoverer {

  private static final Logger log = LoggerFactory.getLogger(WebhookRecoverer.class);

  private final WebhookDispatcher dispatcher;
  private final DeadLetterRecoverer deadLetters;

  WebhookRecoverer(WebhookDispatcher dispatcher, DeadLetterRecoverer deadLetters) {
    this.dispatcher = dispatcher;
    this.deadLetters = deadLetters;
  }

  @Override
  public void recover(Message message, Throwable cause) {
    if (DeadLetterRecoverer.stopping()) {
      throw deadLetters.handBack(message, cause);
    }
    var eventId = eventId(message);
    var givenUp = eventId == null || giveUp(eventId, cause);
    if (givenUp
        && NestedExceptionUtils.getMostSpecificCause(cause) instanceof WebhookRetryException) {
      log.atWarn().addKeyValue("eventId", eventId).log("Webhook deliveries failed for good");
      throw deadLetters.rejection(message, cause);
    }
    deadLetters.recover(message, cause); // logs any other failure, also a failed give-up
  }

  /**
   * Gives up the pending deliveries of the event.
   *
   * @return {@code false} if that failed too, e.g. with the database down; the failure is then
   *     attached to the cause and the deliveries stay pending
   */
  private boolean giveUp(UUID eventId, Throwable cause) {
    try {
      dispatcher.giveUp(eventId);
      return true;
    } catch (RuntimeException failure) {
      cause.addSuppressed(failure);
      return false;
    }
  }

  /** The message ID is the event ID, so even an unreadable event can be named. */
  private static @Nullable UUID eventId(Message message) {
    var messageId = message.getMessageProperties().getMessageId();
    if (messageId == null) {
      return null;
    }
    try {
      return UUID.fromString(messageId);
    } catch (IllegalArgumentException notAnEventId) {
      return null;
    }
  }
}
