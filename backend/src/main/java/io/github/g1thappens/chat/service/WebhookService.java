package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.domain.Room;
import io.github.g1thappens.chat.domain.Webhook;
import io.github.g1thappens.chat.persistence.RoomRepository;
import io.github.g1thappens.chat.persistence.WebhookDeliveryRepository;
import io.github.g1thappens.chat.persistence.WebhookRepository;
import io.github.g1thappens.chat.service.model.ConflictException;
import io.github.g1thappens.chat.service.model.CreateWebhook;
import io.github.g1thappens.chat.service.model.CreatedWebhookView;
import io.github.g1thappens.chat.service.model.CursorPage;
import io.github.g1thappens.chat.service.model.ForbiddenException;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.Limits;
import io.github.g1thappens.chat.service.model.NotFoundException;
import io.github.g1thappens.chat.service.model.PageQuery;
import io.github.g1thappens.chat.service.model.WebhookDeliveryView;
import io.github.g1thappens.chat.service.model.WebhookView;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registers outgoing webhooks and shows their deliveries. Only the creator of a room manages its
 * webhooks; {@link WebhookDispatcher} delivers to them.
 */
@Service
public class WebhookService {

  private final RoomRepository rooms;
  private final WebhookRepository webhooks;
  private final WebhookDeliveryRepository deliveries;
  private final WebhookProperties properties;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public WebhookService(
      RoomRepository rooms,
      WebhookRepository webhooks,
      WebhookDeliveryRepository deliveries,
      WebhookProperties properties,
      Clock clock) {
    this.rooms = rooms;
    this.webhooks = webhooks;
    this.deliveries = deliveries;
    this.properties = properties;
    this.clock = clock;
  }

  /**
   * Registers a webhook that receives the messages posted to the room from now on. The secret that
   * signs its deliveries is returned this once.
   *
   * @throws InvalidInputException if the URL uses plain http, which only local development allows
   * @throws NotFoundException if the room does not exist
   * @throws ForbiddenException if the user did not create the room
   * @throws ConflictException if the room has the maximum number of webhooks
   */
  @Transactional
  public CreatedWebhookView create(UUID userId, UUID roomId, CreateWebhook command) {
    if (!command.secure() && !properties.allowInsecureHttp()) {
      throw new InvalidInputException("url", "must use https");
    }
    // the room lock serializes registrations, so the limit also holds for parallel ones
    var room = rooms.findForUpdate(roomId).orElseThrow(() -> new NotFoundException("Room", roomId));
    requireCreator(room, userId);
    if (webhooks.countByRoomId(roomId) >= Limits.WEBHOOKS_PER_ROOM_MAX) {
      throw new ConflictException(
          "Room %s already has the maximum of %d webhooks"
              .formatted(roomId, Limits.WEBHOOKS_PER_ROOM_MAX));
    }
    var secret = WebhookSigner.newSecret(random);
    var webhook = webhooks.save(new Webhook(roomId, command.url(), secret, clock.instant()));
    return new CreatedWebhookView(WebhookView.from(webhook), secret);
  }

  /**
   * Lists the webhooks of a room, newest first.
   *
   * @throws NotFoundException if the room does not exist
   * @throws ForbiddenException if the user did not create the room
   */
  @Transactional(readOnly = true)
  public List<WebhookView> list(UUID userId, UUID roomId) {
    managedRoom(userId, roomId);
    return webhooks.findNewest(roomId).stream().map(WebhookView::from).toList();
  }

  /**
   * Returns a webhook of a room.
   *
   * @throws NotFoundException if the room or the webhook does not exist
   * @throws ForbiddenException if the user did not create the room
   */
  @Transactional(readOnly = true)
  public WebhookView get(UUID userId, UUID roomId, UUID webhookId) {
    return WebhookView.from(managedWebhook(userId, roomId, webhookId));
  }

  /**
   * Deletes a webhook with its deliveries. A delivery in progress isn't attempted again.
   *
   * @throws NotFoundException if the room or the webhook does not exist
   * @throws ForbiddenException if the user did not create the room
   */
  @Transactional
  public void delete(UUID userId, UUID roomId, UUID webhookId) {
    webhooks.delete(managedWebhook(userId, roomId, webhookId));
  }

  /**
   * Lists the deliveries of a webhook, newest first.
   *
   * @throws NotFoundException if the room or the webhook does not exist
   * @throws ForbiddenException if the user did not create the room
   * @throws InvalidInputException if the cursor is invalid
   */
  @Transactional(readOnly = true)
  public CursorPage<WebhookDeliveryView> deliveries(
      UUID userId, UUID roomId, UUID webhookId, PageQuery page) {
    var cursor = page.cursor();
    var after = cursor == null ? null : CursorCodec.decodePosition(cursor);
    managedWebhook(userId, roomId, webhookId);
    var limit = Limit.of(page.limit() + 1);
    var rows =
        after == null
            ? deliveries.findNewest(webhookId, limit)
            : deliveries.findNewestBefore(webhookId, after.createdAt(), after.id(), limit);
    return CursorPage.of(
        rows.stream().map(WebhookDeliveryView::from).toList(),
        page.limit(),
        delivery ->
            CursorCodec.encode(new CursorCodec.Position(delivery.createdAt(), delivery.id())));
  }

  private Webhook managedWebhook(UUID userId, UUID roomId, UUID webhookId) {
    managedRoom(userId, roomId);
    return webhooks
        .findByIdAndRoomId(webhookId, roomId)
        .orElseThrow(() -> new NotFoundException("Webhook", webhookId));
  }

  private void managedRoom(UUID userId, UUID roomId) {
    requireCreator(
        rooms.findById(roomId).orElseThrow(() -> new NotFoundException("Room", roomId)), userId);
  }

  private static void requireCreator(Room room, UUID userId) {
    if (!room.getCreatedBy().equals(userId)) {
      throw new ForbiddenException(
          "Only the creator of room %s manages its webhooks".formatted(room.getId()));
    }
  }
}
