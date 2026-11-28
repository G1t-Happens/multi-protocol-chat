package io.github.g1thappens.chat.service.model;

import java.util.UUID;

/**
 * Ends a stream whose consumer fell too far behind: a room subscription, or a chat session whose
 * client leaves its replies unread. No other stream is affected; the consumer resumes after the
 * sequence number of the last message it got.
 */
public final class SubscriberOverflowException extends RuntimeException {

  public SubscriberOverflowException(UUID roomId) {
    this("Subscriber of room %s fell too far behind".formatted(roomId));
  }

  /**
   * @param message what the consumer fell behind on; clients only learn the error code
   */
  public SubscriberOverflowException(String message) {
    super(message);
  }
}
