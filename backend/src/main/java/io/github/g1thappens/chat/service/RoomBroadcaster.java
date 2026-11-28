package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.persistence.MessageRepository;
import io.github.g1thappens.chat.persistence.RoomRepository;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.MessagePosted;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.NotFoundException;
import io.github.g1thappens.chat.service.model.RoomEvent;
import io.github.g1thappens.chat.service.model.SubscriberOverflowException;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.Context;

/**
 * Delivers the events of each room to its live subscribers. Messages arrive exactly once, in
 * sequence order and without gaps, also across reconnects; typing signals are best effort.
 *
 * <p>All subscriptions share one in-memory multicast and filter it by room, which is enough for a
 * single instance. A subscription starts at a resume point: it first replays the stored messages
 * after it, then continues live. If the after-commit callbacks of two sends run in reverse order,
 * the overtaken messages are read from the database, where they're already committed.
 *
 * <p>Publishers never wait for subscribers: each subscription buffers a bounded number of events
 * and delivers them on its own virtual thread. A subscriber that falls further behind gets what is
 * buffered and then a {@link SubscriberOverflowException}; no other subscriber notices.
 *
 * <p>A subscription reads the database with single statements in auto-commit mode, so a stream
 * holds neither a connection nor a transaction while it waits.
 *
 * <p>A message sent within a trace shows its fan-out there: each subscription records the wait for
 * its delivery as a span {@code room deliver}, a child of the sending span, from the moment the
 * message enters its buffer until it's handed to the transport.
 */
@Service
public class RoomBroadcaster implements SmartLifecycle, DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(RoomBroadcaster.class);

  /** Reactor context key under which a subscription names its transport. */
  private static final String TRANSPORT_KEY = RoomBroadcaster.class.getName() + ".transport";

  private final Sinks.Many<RoomEvent> sink = Sinks.many().multicast().directBestEffort();
  private final Lock emitLock = new ReentrantLock(); // a sink rejects concurrent emissions
  private final ExecutorService deliveryThreads =
      Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("room-delivery-", 0).factory());

  /**
   * Passes the threads to Reactor as a plain {@code Executor}. Reactor cancels the tasks of an
   * {@code ExecutorService} with an interrupt, and an interrupted virtual thread closes the socket
   * of a running database query, so a client leaving during a replay would break a pooled
   * connection.
   */
  @SuppressWarnings("UnnecessaryMethodReference") // hides the ExecutorService on purpose
  private final Scheduler deliveryScheduler = Schedulers.fromExecutor(deliveryThreads::execute);

  private final RoomRepository rooms;
  private final MessageRepository messages;
  private final StreamProperties properties;
  private final Tracer tracer;
  private volatile boolean running;

  public RoomBroadcaster(
      RoomRepository rooms,
      MessageRepository messages,
      StreamProperties properties,
      Tracer tracer) {
    this.rooms = rooms;
    this.messages = messages;
    this.properties = properties;
    this.tracer = tracer;
  }

  /**
   * Names the transport of a subscription, which its delivery spans carry as {@code
   * chat.transport}. Goes into the subscription's Reactor context: {@code
   * subscribe(…).contextWrite(RoomBroadcaster.transport("sse"))}.
   */
  public static Context transport(String name) {
    return Context.of(TRANSPORT_KEY, name);
  }

  /**
   * Subscribes to the events of a room. Messages start after {@code afterSeq}: first the stored
   * ones, at most the newest {@code replayLimit}, then the live ones.
   *
   * <p>Room and resume point are checked right away, so a client learns about a mistake before its
   * stream starts.
   *
   * @param afterSeq sequence number of the last message the subscriber has, or {@code null} to
   *     receive only new messages
   * @throws NotFoundException if the room does not exist
   * @throws InvalidInputException if {@code afterSeq} is negative or beyond the room's newest
   *     message, which would silently skip messages to come
   */
  public Flux<RoomEvent> subscribe(UUID roomId, @Nullable Long afterSeq) {
    var start = resumePoint(roomId, afterSeq);
    return Flux.deferContextual(context -> {
      var cursor = new ResumeCursor(roomId, start);
      String transport = context.getOrDefault(TRANSPORT_KEY, null);
      return sink.asFlux()
          .filter(event -> event.roomId().equals(roomId))
          // still on the publishing thread, inside the span of the send
          .<ResumeSignal>map(event -> new ResumeSignal.Live(event, startDelivery(event, transport)))
          .onBackpressureBuffer(properties.subscriberBuffer())
          .mergeWith(
              Mono.just(ResumeSignal.CatchUp.INSTANCE)) // after the live one, so there's no gap
          .publishOn(deliveryScheduler, 1) // prefetch 1 keeps the events waiting in the buffer
          .concatMapIterable(cursor::advance, 1)
          .onErrorMap(Exceptions::isOverflow, overflow -> new SubscriberOverflowException(roomId));
    });
  }

  /**
   * Subscribes to the messages of a room, without typing signals, like {@link #subscribe}.
   *
   * @throws NotFoundException if the room does not exist
   * @throws InvalidInputException if {@code afterSeq} is negative or beyond the room's newest
   *     message
   */
  public Flux<MessageView> messages(UUID roomId, @Nullable Long afterSeq) {
    return subscribe(roomId, afterSeq)
        .ofType(RoomEvent.MessageAdded.class)
        .map(RoomEvent.MessageAdded::message);
  }

  /** Tells the subscribers of a room that a user started or stopped typing. */
  public void typing(UUID roomId, UUID userId, boolean typing) {
    emit(new RoomEvent.TypingChanged(roomId, userId, typing));
  }

  /** Runs after the commit, so subscribers only see stored messages and can read them. */
  @TransactionalEventListener
  void broadcast(MessagePosted event) {
    emit(new RoomEvent.MessageAdded(event.message()));
  }

  @Override
  public void start() {
    running = true;
  }

  /**
   * Completes all subscriptions. The default phase, the highest one, stops this bean before the web
   * server's graceful shutdown waits for open requests, so streams end right away. The gRPC server
   * stops in the same phase and waits for its open calls too: within a phase beans stop in
   * registration order, and this bean is registered before any auto-configured one.
   */
  @Override
  public void stop() {
    running = false;
    emitLock.lock();
    try {
      sink.tryEmitComplete(); // only fails if it completed before, then there's nothing to do
    } finally {
      emitLock.unlock();
    }
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  @Override
  public void destroy() {
    deliveryScheduler.dispose();
    deliveryThreads.shutdown(); // running deliveries finish on their own, without an interrupt
  }

  private long resumePoint(UUID roomId, @Nullable Long afterSeq) {
    long lastMessageSeq =
        rooms.findLastMessageSeq(roomId).orElseThrow(() -> new NotFoundException("Room", roomId));
    if (afterSeq == null) {
      return lastMessageSeq;
    }
    if (afterSeq < 0 || afterSeq > lastMessageSeq) {
      throw new InvalidInputException(
          "afterSeq", "must be between 0 and %d".formatted(lastMessageSeq));
    }
    return afterSeq;
  }

  private void emit(RoomEvent event) {
    Sinks.EmitResult result;
    emitLock.lock();
    try {
      result = sink.tryEmitNext(event);
    } finally {
      emitLock.unlock();
    }
    // no subscribers or already stopped means nobody listens, that's fine
    if (result.isFailure()
        && result != Sinks.EmitResult.FAIL_ZERO_SUBSCRIBER
        && result != Sinks.EmitResult.FAIL_TERMINATED) {
      log.atWarn()
          .addKeyValue("roomId", event.roomId())
          .addKeyValue("result", result)
          .log("Room event was not broadcast");
    }
  }

  /**
   * Starts the span of a message's delivery to one subscription, as a child of the sending span.
   * Typing signals and messages sent outside a trace get none. If the subscription drops the
   * message (overflow, cancel), the span never ends and is never recorded.
   */
  private @Nullable Span startDelivery(RoomEvent event, @Nullable String transport) {
    if (tracer.currentSpan() == null || !(event instanceof RoomEvent.MessageAdded added)) {
      return null;
    }
    var delivery = tracer.nextSpan().name("room deliver").tag("chat.seq", added.message().seq());
    if (transport != null) {
      delivery.tag("chat.transport", transport);
    }
    return delivery.start();
  }

  /**
   * Hands over a live message within the span of its delivery, if there is one. The span also
   * covers a gap filled from the database and counts the messages handed over: none for a
   * duplicate, more than one after a gap.
   */
  private static List<RoomEvent> delivered(
      @Nullable Span delivery, Supplier<List<RoomEvent>> handOver) {
    if (delivery == null) {
      return handOver.get();
    }
    try {
      var events = handOver.get();
      delivery.tag("chat.messages", events.size());
      return events;
    } catch (RuntimeException failure) {
      delivery.error(failure);
      throw failure;
    } finally {
      delivery.end();
    }
  }

  /** What a subscription's delivery thread works on: a live event or the request to catch up. */
  private sealed interface ResumeSignal {

    /** An event as it was broadcast, with the span of its delivery if it has one. */
    record Live(RoomEvent event, @Nullable Span delivery) implements ResumeSignal {}

    enum CatchUp implements ResumeSignal {
      INSTANCE
    }
  }

  /**
   * Delivery state of one subscription: the sequence number of the last delivered message. Only the
   * subscription's delivery thread touches it, one signal at a time.
   */
  private final class ResumeCursor {

    private final UUID roomId;
    private long lastSeq;

    ResumeCursor(UUID roomId, long lastSeq) {
      this.roomId = roomId;
      this.lastSeq = lastSeq;
    }

    List<RoomEvent> advance(ResumeSignal signal) {
      return switch (signal) {
        case ResumeSignal.CatchUp _ -> stored(Long.MAX_VALUE);
        case ResumeSignal.Live(RoomEvent.TypingChanged typing, _) -> List.of(typing);
        case ResumeSignal.Live(RoomEvent.MessageAdded added, var delivery) ->
            delivered(delivery, () -> live(added));
      };
    }

    private List<RoomEvent> live(RoomEvent.MessageAdded added) {
      var seq = added.message().seq();
      if (seq <= lastSeq) {
        return List.of(); // already replayed, or a duplicate
      }
      if (seq == lastSeq + 1) {
        lastSeq = seq;
        return List.of(added); // the usual case, no database access
      }
      var events = new ArrayList<>(stored(seq)); // overtaken messages are already committed
      events.add(added);
      lastSeq = seq;
      return events;
    }

    /** The newest stored messages after lastSeq and before beforeSeq, oldest first. */
    private List<RoomEvent> stored(long beforeSeq) {
      var newestFirst =
          messages.findRange(roomId, lastSeq, beforeSeq, Limit.of(properties.replayLimit()));
      if (!newestFirst.isEmpty()) {
        lastSeq = newestFirst.getFirst().getSeq();
      }
      return newestFirst.reversed().stream()
          .<RoomEvent>map(message -> new RoomEvent.MessageAdded(MessageView.from(message)))
          .toList();
    }
  }
}
