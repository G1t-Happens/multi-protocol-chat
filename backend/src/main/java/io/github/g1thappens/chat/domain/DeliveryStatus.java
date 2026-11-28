package io.github.g1thappens.chat.domain;

/** Where the delivery of an event to a webhook stands. */
public enum DeliveryStatus {
  /** Not delivered yet; another attempt follows. */
  PENDING,
  /** The receiver accepted the event with a 2xx status. */
  SUCCESS,
  /** Given up: the receiver refused the event, or every attempt failed. */
  FAILED
}
