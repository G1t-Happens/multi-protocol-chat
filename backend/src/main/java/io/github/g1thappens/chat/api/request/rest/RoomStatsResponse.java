package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.RoomStatsView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

@Schema(description = "Counted from the events of the room, so it follows its messages by a moment")
record RoomStatsResponse(
    long messageCount,
    @Schema(description = "Time of the latest counted message; null while none is counted")
        @Nullable Instant lastMessageAt) {

  static RoomStatsResponse from(RoomStatsView stats) {
    return new RoomStatsResponse(stats.messageCount(), stats.lastMessageAt());
  }
}
