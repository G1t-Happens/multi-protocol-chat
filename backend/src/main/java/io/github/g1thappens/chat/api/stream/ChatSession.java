package io.github.g1thappens.chat.api.stream;

import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.RoomBroadcaster;
import io.github.g1thappens.chat.service.model.ChatException;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.RoomEvent;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * A bidirectional chat session of one user, independent of the transport, opened through {@link
 * ChatSessions}.
 *
 * <p>The transport subscribes to {@link #events()} once, writes each event to its client and passes
 * every parsed command to {@link #handle} from its receive callback, one at a time. Acks, failures
 * and the events of all joined rooms share this one stream, so the transport has a single writer.
 * Cancelling the subscription ends the session: all room feeds stop and the user's typing
 * indicators are reset.
 *
 * <p>A failed command becomes a {@link ChatEvent.Failure} and the session stays open. The event
 * stream only fails for what ends the whole session: a client too slow for its rooms or its replies
 * ({@link SubscriberOverflowException}) or an unexpected error. It completes on shutdown.
 */
public final class ChatSession {

  private final UUID userId;
  private final MessageService messages;
  private final RoomBroadcaster broadcaster;
  private final StreamMetrics metrics;
  private final StreamMetrics.Transport transport;
  private final int maxRooms;
  private final int replyBuffer;

  /** One inner publisher per answer and per room feed, only {@link #handle} emits here. */
  private final Sinks.Many<Publisher<ChatEvent>> outbound =
      Sinks.many().unicast().onBackpressureBuffer();

  /**
   * Acks and failures the transport hasn't taken yet. Room feeds are bounded by their
   * subscriptions, this count bounds the replies of a client that sends commands but doesn't read.
   */
  private final AtomicInteger unreadReplies = new AtomicInteger();

  /** Completes when the broadcaster ends a room feed by itself, which only happens on shutdown. */
  private final Sinks.Empty<Void> shutdown = Sinks.empty();

  /** The joined rooms. A membership leaves the map when it ends, possibly on another thread. */
  private final Map<UUID, Membership> rooms = new ConcurrentHashMap<>();

  ChatSession(
      UUID userId,
      MessageService messages,
      RoomBroadcaster broadcaster,
      StreamMetrics metrics,
      StreamMetrics.Transport transport,
      int maxRooms,
      int replyBuffer) {
    this.userId = userId;
    this.messages = messages;
    this.broadcaster = broadcaster;
    this.metrics = metrics;
    this.transport = transport;
    this.maxRooms = maxRooms;
    this.replyBuffer = replyBuffer;
  }

  /** The events for the client. Subscribe once, before the first command. */
  public Flux<ChatEvent> events() {
    return Flux.merge(outbound.asFlux(), Integer.MAX_VALUE)
        .doOnNext(this::taken)
        .takeUntilOther(shutdown.asMono());
  }

  /**
   * Handles a command, called by the transport from its receive callback, one at a time. An
   * expected failure is answered with a {@link ChatEvent.Failure}. An unexpected one fails the
   * event stream, which ends all room feeds and tells the transport to close. It never leaves this
   * method as an exception, so the event stream stays the only way a session ends.
   */
  public void handle(ChatCommand command) {
    try {
      switch (command) {
        case ChatCommand.Join join -> join(join);
        case ChatCommand.Leave leave -> leave(leave);
        case ChatCommand.Send send -> send(send);
        case ChatCommand.SetTyping typing -> setTyping(typing);
      }
    } catch (ChatException failure) {
      reject(command.requestId(), failure);
    } catch (RuntimeException unexpected) {
      outbound.tryEmitError(unexpected);
    }
  }

  /** Answers with a failure, also for input the transport couldn't parse into a command. */
  public void reject(@Nullable String requestId, ChatException failure) {
    var violations =
        failure instanceof InvalidInputException invalid
            ? invalid.violations()
            : List.<FieldViolation>of();
    reply(
        new ChatEvent.Failure(requestId, ErrorCode.of(failure), failure.getMessage(), violations));
  }

  private void join(ChatCommand.Join command) {
    var roomId = command.roomId();
    if (rooms.containsKey(roomId)) {
      reply(ChatEvent.Ack.of(command.requestId())); // already joined, one feed per room
      return;
    }
    if (rooms.size() >= maxRooms) {
      var detail = "A session can join at most %d rooms".formatted(maxRooms);
      reply(
          new ChatEvent.Failure(
              command.requestId(), ErrorCode.RESOURCE_EXHAUSTED, detail, List.of()));
      return;
    }
    var subscription =
        broadcaster.subscribe(
            roomId, command.afterSeq()); // checks room and resume point right away
    var membership = new Membership(roomId);
    var feed =
        metrics
            .track(subscription, transport)
            .doOnComplete(this::endOnShutdown)
            .filter(event -> !isOwnTyping(event))
            .map(ChatSession::toChatEvent)
            .takeUntilOther(membership.leaving())
            .doOnSubscribe(_ -> rooms.put(roomId, membership))
            .doFinally(_ -> membership.end());
    // acked after the checks and before the feed, which loses nothing thanks to the resume point
    if (admitReply()) {
      var acknowledged = Mono.<ChatEvent>just(ChatEvent.Ack.of(command.requestId()));
      outbound.tryEmitNext(acknowledged.concatWith(feed));
    }
  }

  private void leave(ChatCommand.Leave command) {
    var membership = rooms.get(command.roomId());
    if (membership != null) {
      membership.leave(); // counts as left right away, so a new join opens a new feed
    }
    reply(
        ChatEvent.Ack.of(command.requestId())); // leaving a room that wasn't joined changes nothing
  }

  private void send(ChatCommand.Send command) {
    var message = messages.post(userId, command.message());
    reply(new ChatEvent.Ack(command.requestId(), message.id(), message.seq()));
  }

  private void setTyping(ChatCommand.SetTyping command) {
    var membership = rooms.get(command.roomId());
    if (membership == null) {
      throw new InvalidInputException("roomId", "must be a joined room");
    }
    membership.setTyping(command.typing());
  }

  private void reply(ChatEvent event) {
    if (admitReply()) {
      outbound.tryEmitNext(Mono.just(event)); // only fails once the session has ended
    }
  }

  /**
   * Counts a reply before it's emitted. A client that leaves more replies unread than the buffer
   * holds loses its session right away, like a subscriber that falls too far behind its rooms.
   *
   * @return whether the reply may be emitted
   */
  private boolean admitReply() {
    if (unreadReplies.incrementAndGet() <= replyBuffer) {
      return true;
    }
    var overflow = "Client left %d replies of its chat session unread".formatted(replyBuffer);
    outbound.tryEmitError(
        new SubscriberOverflowException(overflow)); // overtakes everything that is buffered
    return false;
  }

  /** The transport took an event, so a reply no longer counts as unread. */
  private void taken(ChatEvent event) {
    switch (event) {
      case ChatEvent.Ack _, ChatEvent.Failure _ -> unreadReplies.decrementAndGet();
      case ChatEvent.MessageAdded _, ChatEvent.TypingChanged _ -> {} // bounded per room feed
    }
  }

  private void endOnShutdown() {
    shutdown.tryEmitEmpty(); // all feeds end at once on shutdown, the first one wins
  }

  /** The user's own typing signals aren't echoed. */
  private boolean isOwnTyping(RoomEvent event) {
    return event instanceof RoomEvent.TypingChanged typing && typing.userId().equals(userId);
  }

  private static ChatEvent toChatEvent(RoomEvent event) {
    return switch (event) {
      case RoomEvent.MessageAdded added -> new ChatEvent.MessageAdded(added.message());
      case RoomEvent.TypingChanged typing ->
          new ChatEvent.TypingChanged(typing.roomId(), typing.userId(), typing.typing());
    };
  }

  /**
   * The session's subscription to one room and the user's typing state there. It ends when the
   * client leaves the room or when its feed ends, on any thread, hence the lock around the typing
   * state.
   */
  private final class Membership {

    private final UUID roomId;
    private final Sinks.Empty<Void> leaving = Sinks.empty();
    private boolean typing; // guarded by this
    private boolean ended; // guarded by this

    Membership(UUID roomId) {
      this.roomId = roomId;
    }

    Mono<Void> leaving() {
      return leaving.asMono();
    }

    /**
     * Ends the membership right away, then its feed. The feed ends on the thread that may still be
     * handing a message of the room to the transport, possibly a moment later; a new join of the
     * room doesn't wait for that.
     */
    void leave() {
      end();
      leaving.tryEmitEmpty(); // outside the lock, ending the feed may deliver to the transport
    }

    synchronized void setTyping(boolean typing) {
      if (!ended && this.typing != typing) {
        this.typing = typing;
        broadcaster.typing(roomId, userId, typing);
      }
    }

    /** Ends the membership once, however often it's called, so no typing indicator outlives it. */
    synchronized void end() {
      setTyping(false);
      ended = true;
      rooms.remove(roomId, this); // keeps the membership of a later join
    }
  }
}
