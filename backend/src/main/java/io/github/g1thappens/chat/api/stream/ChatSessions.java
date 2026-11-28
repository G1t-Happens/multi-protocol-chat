package io.github.g1thappens.chat.api.stream;

import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomBroadcaster;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Opens the bidirectional chat sessions of all transports that have one. */
@Component
public final class ChatSessions {

  private final MessageService messages;
  private final RoomBroadcaster broadcaster;
  private final StreamMetrics metrics;
  private final int maxRooms;
  private final int replyBuffer;

  public ChatSessions(
      MessageService messages,
      RoomBroadcaster broadcaster,
      StreamMetrics metrics,
      TransportProperties properties) {
    this.messages = messages;
    this.broadcaster = broadcaster;
    this.metrics = metrics;
    this.maxRooms = properties.maxRoomsPerSession();
    this.replyBuffer = properties.replyBuffer();
  }

  /** A new session for the user; the rooms it joins count as streams of the transport. */
  public ChatSession open(UUID userId, StreamMetrics.Transport transport) {
    return new ChatSession(
        userId, messages, broadcaster, metrics, transport, maxRooms, replyBuffer);
  }
}
