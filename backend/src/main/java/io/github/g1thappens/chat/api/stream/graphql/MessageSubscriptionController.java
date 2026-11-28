package io.github.g1thappens.chat.api.stream.graphql;

import io.github.g1thappens.chat.api.Ids;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.github.g1thappens.chat.service.RoomBroadcaster;
import io.github.g1thappens.chat.service.model.MessageView;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

/**
 * The messages of a room as a subscription. It completes on shutdown and ends with an error for a
 * client that reads too slowly; either way the client subscribes again with the {@code seq} of its
 * last message.
 */
@Controller
class MessageSubscriptionController {

  private final RoomBroadcaster broadcaster;
  private final StreamMetrics metrics;

  MessageSubscriptionController(RoomBroadcaster broadcaster, StreamMetrics metrics) {
    this.broadcaster = broadcaster;
    this.metrics = metrics;
  }

  /** Invalid arguments fail before the stream starts, with a single error and no message. */
  @SubscriptionMapping
  Flux<MessageView> messageAdded(@Argument String roomId, @Argument @Nullable Long afterSeq) {
    var messages = broadcaster.messages(Ids.parse("roomId", roomId), afterSeq);
    return metrics.track(messages, StreamMetrics.Transport.GRAPHQL);
  }
}
