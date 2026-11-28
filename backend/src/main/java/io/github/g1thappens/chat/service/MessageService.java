package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.domain.Message;
import io.github.g1thappens.chat.persistence.MessageRepository;
import io.github.g1thappens.chat.persistence.RoomRepository;
import io.github.g1thappens.chat.service.model.ConflictException;
import io.github.g1thappens.chat.service.model.CursorPage;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.MessagePosted;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.NotFoundException;
import io.github.g1thappens.chat.service.model.PageQuery;
import io.github.g1thappens.chat.service.model.PostMessage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/** Stores and lists the messages of rooms, numbered without gaps per room. */
@Service
public class MessageService {

  private final RoomRepository rooms;
  private final MessageRepository messages;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final Counter posted;

  public MessageService(
      RoomRepository rooms,
      MessageRepository messages,
      ApplicationEventPublisher events,
      Clock clock,
      MeterRegistry meterRegistry) {
    this.rooms = rooms;
    this.messages = messages;
    this.events = events;
    this.clock = clock;
    this.posted =
        Counter.builder("chat.messages.posted")
            .description("Messages stored, counted after commit")
            .register(meterRegistry);
  }

  /**
   * Stores a message under the next sequence number of its room.
   *
   * <p>The room's row lock serializes concurrent sends, so sequence numbers are gapless and follow
   * the commit order. A retry with the same {@code clientMessageId} and text returns the original
   * message and publishes no second {@link MessagePosted}.
   *
   * @throws NotFoundException if the room does not exist
   * @throws ConflictException if the {@code clientMessageId} was used before with a different text
   */
  @Transactional
  public MessageView post(UUID authorId, PostMessage command) {
    var room =
        rooms
            .findForUpdate(command.roomId())
            .orElseThrow(() -> new NotFoundException("Room", command.roomId()));
    var clientMessageId = command.clientMessageId();
    if (clientMessageId != null) {
      var existing =
          messages.findByRoomIdAndAuthorIdAndClientMessageId(
              room.getId(), authorId, clientMessageId);
      if (existing.isPresent()) {
        return replay(existing.get(), command);
      }
    }
    var message =
        messages.save(
            new Message(
                room.getId(),
                room.allocateMessageSeq(),
                authorId,
                command.text(),
                clientMessageId,
                clock.instant()));
    var view = MessageView.from(message);
    events.publishEvent(new MessagePosted(UUID.randomUUID(), view)); // consumed after the commit
    return view;
  }

  /**
   * Lists the messages of a room, newest first.
   *
   * @throws NotFoundException if the room does not exist
   * @throws InvalidInputException if the cursor is invalid
   */
  @Transactional(readOnly = true)
  public CursorPage<MessageView> list(UUID roomId, PageQuery page) {
    var cursor = page.cursor();
    var beforeSeq = cursor == null ? null : CursorCodec.decodeSeq(cursor);
    if (!rooms.existsById(roomId)) {
      throw new NotFoundException("Room", roomId);
    }
    var limit = Limit.of(page.limit() + 1);
    var rows =
        beforeSeq == null
            ? messages.findNewest(roomId, limit)
            : messages.findNewestBefore(roomId, beforeSeq, limit);
    return CursorPage.of(
        rows.stream().map(MessageView::from).toList(),
        page.limit(),
        message -> CursorCodec.encode(message.seq()));
  }

  /**
   * Returns one message of a room.
   *
   * @throws NotFoundException if the room has no such message
   */
  @Transactional(readOnly = true)
  public MessageView get(UUID roomId, UUID messageId) {
    return messages
        .findByIdAndRoomId(messageId, roomId)
        .map(MessageView::from)
        .orElseThrow(() -> new NotFoundException("Message", messageId));
  }

  /** Only counts what was really stored, rolled-back sends never reach this listener. */
  @TransactionalEventListener
  void countPosted(MessagePosted event) {
    posted.increment();
  }

  private static MessageView replay(Message original, PostMessage command) {
    if (!original.getText().equals(command.text())) {
      throw new ConflictException(
          "clientMessageId %s was already used for a different text"
              .formatted(command.clientMessageId()));
    }
    return MessageView.from(original);
  }
}
