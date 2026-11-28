package io.github.g1thappens.chat.api.events.messaging;

import io.github.g1thappens.chat.service.model.MessageView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A CloudEvent 1.0 in structured mode: attributes and data in one JSON document. It goes through
 * RabbitMQ and on to the webhooks byte for byte. There is only one event type, so the data has its
 * type; with a second event, the data would become a type parameter.
 *
 * @param source where the event happened: this application
 * @param type the type, versioned in its name: a change that breaks readers gets a new type
 * @param time when the message was posted
 */
@Schema(description = "A CloudEvent 1.0 in structured mode")
record CloudEvent(
    @Schema(example = SPEC_VERSION) String specversion,
    @Schema(description = "ID of the event; a repeated delivery carries the same") UUID id,
    @Schema(example = SOURCE) String source,
    @Schema(example = MESSAGE_POSTED) String type,
    Instant time,
    @Schema(example = DATA_CONTENT_TYPE) String datacontenttype,
    MessagePostedData data) {

  /** Media type of a CloudEvent in structured mode, in AMQP and HTTP. */
  static final String CONTENT_TYPE = "application/cloudevents+json";

  static final String MESSAGE_POSTED = "io.github.g1thappens.chat.message.posted.v1";

  private static final String SPEC_VERSION = "1.0";
  private static final String SOURCE = "/chat-showcase";
  private static final String DATA_CONTENT_TYPE = "application/json";

  /** Rejects an event this application can't read, so that it counts as unreadable. */
  CloudEvent {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(time, "time");
    Objects.requireNonNull(data, "data");
    if (!SPEC_VERSION.equals(specversion) || !MESSAGE_POSTED.equals(type)) {
      throw new IllegalArgumentException(
          "Unsupported event: specversion %s, type %s".formatted(specversion, type));
    }
  }

  /** The event for a stored message. */
  static CloudEvent messagePosted(UUID id, MessageView message) {
    return new CloudEvent(
        SPEC_VERSION,
        id,
        SOURCE,
        MESSAGE_POSTED,
        message.createdAt(),
        DATA_CONTENT_TYPE,
        MessagePostedData.from(message));
  }
}
