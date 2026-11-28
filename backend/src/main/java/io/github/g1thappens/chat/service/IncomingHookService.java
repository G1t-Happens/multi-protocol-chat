package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.domain.IncomingHook;
import io.github.g1thappens.chat.domain.Room;
import io.github.g1thappens.chat.persistence.IncomingHookRepository;
import io.github.g1thappens.chat.persistence.RoomRepository;
import io.github.g1thappens.chat.service.model.ConflictException;
import io.github.g1thappens.chat.service.model.CreatedIncomingHookView;
import io.github.g1thappens.chat.service.model.ForbiddenException;
import io.github.g1thappens.chat.service.model.IncomingHookView;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.InvalidSignatureException;
import io.github.g1thappens.chat.service.model.Limits;
import io.github.g1thappens.chat.service.model.NotFoundException;
import io.github.g1thappens.chat.service.model.PostMessage;
import io.github.g1thappens.chat.service.model.WebhookHeaders;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Incoming hooks: an external sender like a bot posts messages to a room without an access token,
 * signing each request after Standard Webhooks with the hook's secret. Only the creator of a room
 * manages its incoming hooks, and the messages appear in the creator's name.
 */
@Service
public class IncomingHookService {

  private final RoomRepository rooms;
  private final IncomingHookRepository hooks;
  private final MessageService messages;
  private final JsonMapper jsonMapper;
  private final WebhookProperties properties;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public IncomingHookService(
      RoomRepository rooms,
      IncomingHookRepository hooks,
      MessageService messages,
      JsonMapper jsonMapper,
      WebhookProperties properties,
      Clock clock) {
    this.rooms = rooms;
    this.hooks = hooks;
    this.messages = messages;
    this.jsonMapper = jsonMapper;
    this.properties = properties;
    this.clock = clock;
  }

  /**
   * Creates an incoming hook for a room. The secret its sender signs requests with is only returned
   * this once.
   *
   * @throws NotFoundException if the room does not exist
   * @throws ForbiddenException if the user did not create the room
   * @throws ConflictException if the room has the maximum number of incoming hooks
   */
  @Transactional
  public CreatedIncomingHookView create(UUID userId, UUID roomId) {
    // the room lock serializes creations, so the limit also holds for parallel ones
    var room = rooms.findForUpdate(roomId).orElseThrow(() -> new NotFoundException("Room", roomId));
    requireCreator(room, userId);
    if (hooks.countByRoomId(roomId) >= Limits.INCOMING_HOOKS_PER_ROOM_MAX) {
      throw new ConflictException(
          "Room %s already has the maximum of %d incoming hooks"
              .formatted(roomId, Limits.INCOMING_HOOKS_PER_ROOM_MAX));
    }
    var secret = WebhookSigner.newSecret(random);
    var hook = hooks.save(new IncomingHook(roomId, secret, userId, clock.instant()));
    return new CreatedIncomingHookView(IncomingHookView.from(hook), secret);
  }

  /**
   * Lists the incoming hooks of a room, newest first.
   *
   * @throws NotFoundException if the room does not exist
   * @throws ForbiddenException if the user did not create the room
   */
  @Transactional(readOnly = true)
  public List<IncomingHookView> list(UUID userId, UUID roomId) {
    managedRoom(userId, roomId);
    return hooks.findNewest(roomId).stream().map(IncomingHookView::from).toList();
  }

  /**
   * Returns an incoming hook of a room.
   *
   * @throws NotFoundException if the room or the hook does not exist
   * @throws ForbiddenException if the user did not create the room
   */
  @Transactional(readOnly = true)
  public IncomingHookView get(UUID userId, UUID roomId, UUID hookId) {
    return IncomingHookView.from(managedHook(userId, roomId, hookId));
  }

  /**
   * Deletes an incoming hook; its sender can't post anymore.
   *
   * @throws NotFoundException if the room or the hook does not exist
   * @throws ForbiddenException if the user did not create the room
   */
  @Transactional
  public void delete(UUID userId, UUID roomId, UUID hookId) {
    hooks.delete(managedHook(userId, roomId, hookId));
  }

  /**
   * Posts the message of a signed request to the hook's room, in the name of its creator.
   *
   * <p>The signature covers the body exactly as received, so it's checked before parsing. The
   * request's {@code webhook-id} becomes the {@code clientMessageId}, so a repeated request stores
   * no second message.
   *
   * <p>Not transactional on purpose: checking the signature needs no database connection, and the
   * message is stored in a transaction of its own.
   *
   * @param body the body exactly as received, {@code {"text": "…"}}
   * @throws NotFoundException if the hook does not exist
   * @throws InvalidSignatureException if the request is not signed with the secret of the hook, or
   *     its timestamp lies outside the tolerance
   * @throws InvalidInputException if the body or its text is invalid, or the {@code webhook-id} has
   *     more than 64 characters
   * @throws ConflictException if the {@code webhook-id} was used before for another text
   */
  public void receive(UUID hookId, WebhookHeaders headers, byte[] body) {
    var hook =
        hooks.findById(hookId).orElseThrow(() -> new NotFoundException("Incoming hook", hookId));
    var now = clock.instant();
    if (!WebhookSigner.verify(
        hook.getSecret(), headers, body, now, properties.signatureTolerance())) {
      throw new InvalidSignatureException();
    }
    var webhookId = Objects.requireNonNull(headers.id()); // the signature check requires it
    if (webhookId.isBlank() || webhookId.length() > Limits.CLIENT_MESSAGE_ID_MAX) {
      throw new InvalidInputException(
          "webhook-id",
          "must be 1-%d characters and not blank".formatted(Limits.CLIENT_MESSAGE_ID_MAX));
    }
    messages.post(hook.getCreatedBy(), new PostMessage(hook.getRoomId(), textOf(body), webhookId));
  }

  private String textOf(byte[] body) {
    try {
      // Jackson reads the JSON literal null as null instead of failing
      @Nullable IncomingMessage message = jsonMapper.readValue(body, IncomingMessage.class);
      var text = message == null ? null : message.text();
      if (text != null) {
        return text;
      }
    } catch (JacksonException notJson) {
      // reported below, like a missing text
    }
    throw new InvalidInputException("text", "is required in a JSON body {\"text\": \"…\"}");
  }

  private IncomingHook managedHook(UUID userId, UUID roomId, UUID hookId) {
    managedRoom(userId, roomId);
    return hooks
        .findByIdAndRoomId(hookId, roomId)
        .orElseThrow(() -> new NotFoundException("Incoming hook", hookId));
  }

  private void managedRoom(UUID userId, UUID roomId) {
    requireCreator(
        rooms.findById(roomId).orElseThrow(() -> new NotFoundException("Room", roomId)), userId);
  }

  private static void requireCreator(Room room, UUID userId) {
    if (!room.getCreatedBy().equals(userId)) {
      throw new ForbiddenException(
          "Only the creator of room %s manages its incoming hooks".formatted(room.getId()));
    }
  }

  /** Body of a signed request; Jackson leaves the text {@code null} if it's missing. */
  private record IncomingMessage(@Nullable String text) {}
}
