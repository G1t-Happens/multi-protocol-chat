package io.github.g1thappens.chat.api.stream.sse;

import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.api.MessageResponse;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.github.g1thappens.chat.api.stream.TransportProperties;
import io.github.g1thappens.chat.service.RoomBroadcaster;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The messages of a room as server-sent events. Each message is a {@code message.new} event with
 * its sequence number as {@code id}, so the standard {@code Last-Event-ID} resumes without gaps.
 */
@RestController
@Tag(name = "Messages")
class RoomStreamController {

  private static final Logger log = LoggerFactory.getLogger(RoomStreamController.class);

  private final RoomBroadcaster broadcaster;
  private final StreamMetrics metrics;
  private final TransportProperties properties;

  RoomStreamController(
      RoomBroadcaster broadcaster, StreamMetrics metrics, TransportProperties properties) {
    this.broadcaster = broadcaster;
    this.metrics = metrics;
    this.properties = properties;
  }

  @GetMapping(path = "/api/v1/rooms/{roomId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(
      summary = "Stream the messages of a room as server-sent events",
      description =
          "Each message is an event message.new with its seq as id. Without a resume point only"
              + " new messages arrive, after one the missed ones come first (at most 1000)."
              + " A comment ping keeps the stream open. A client that falls too far behind gets a"
              + " last event error with code resource_exhausted and reconnects to resume.")
  @SecurityRequirement(name = "bearer")
  @SecurityRequirement(name = "streamTicket")
  @ApiResponse(
      responseCode = "200",
      description = "The stream; it ends only on shutdown or with an error event",
      content =
          @Content(
              mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
              schema = @Schema(type = "string")))
  ResponseEntity<Flux<ServerSentEvent<Object>>> streamRoom(
      @PathVariable UUID roomId,
      @Parameter(description = "Seq of the last message received, sent by EventSource")
          @RequestHeader(name = "Last-Event-ID", required = false)
          @Nullable Long lastEventIdHeader,
      @Parameter(description = "Like Last-Event-ID, for a reconnect with a new ticket")
          @RequestParam(required = false)
          @Nullable Long lastEventId) {
    var afterSeq = lastEventIdHeader != null ? lastEventIdHeader : lastEventId;
    var messages = broadcaster.messages(roomId, afterSeq); // fails before the stream starts
    var events =
        metrics
            .track(messages, StreamMetrics.Transport.SSE)
            .map(RoomStreamController::messageEvent)
            .onErrorResume(error -> Mono.just(errorEvent(roomId, error)));
    var stream =
        events
            .publish(shared -> shared.mergeWith(heartbeats().takeUntilOther(shared.then())))
            .startWith(connected());
    // otherwise proxies like nginx would buffer the stream
    return ResponseEntity.ok().header("X-Accel-Buffering", "no").body(stream);
  }

  private ServerSentEvent<Object> connected() {
    return ServerSentEvent.builder().retry(properties.sseRetry()).comment("connected").build();
  }

  /** Comments that keep proxies from closing a quiet stream and reveal a client that is gone. */
  private Flux<ServerSentEvent<Object>> heartbeats() {
    return Flux.interval(properties.sseHeartbeat())
        .onBackpressureDrop() // a heartbeat that can't be written now isn't needed later
        .map(_ -> ServerSentEvent.builder().comment("ping").build());
  }

  private static ServerSentEvent<Object> messageEvent(MessageView message) {
    return ServerSentEvent.<Object>builder(MessageResponse.from(message))
        .id(Long.toString(message.seq()))
        .event("message.new")
        .build();
  }

  /** The last event of a stream that can't go on; the client resumes after its last message. */
  private static ServerSentEvent<Object> errorEvent(UUID roomId, Throwable error) {
    var failure =
        error instanceof SubscriberOverflowException
            ? new StreamError(ErrorCode.RESOURCE_EXHAUSTED, "Client fell too far behind")
            : unexpected(roomId, error);
    return ServerSentEvent.<Object>builder(failure).event("error").build();
  }

  private static StreamError unexpected(UUID roomId, Throwable error) {
    log.atError().addKeyValue("roomId", roomId).setCause(error).log("Room stream failed");
    return new StreamError(ErrorCode.INTERNAL, "An unexpected error occurred");
  }

  record StreamError(String code, String message) {

    StreamError(ErrorCode code, String message) {
      this(code.value(), message);
    }
  }
}
