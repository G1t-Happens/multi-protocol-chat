package io.github.g1thappens.chat.persistence;

import io.github.g1thappens.chat.domain.WebhookDelivery;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

  List<WebhookDelivery> findByEventId(UUID eventId);

  /** First page of a webhook's deliveries, newest first. */
  @Query(
      """
      select d from WebhookDelivery d
      where d.webhookId = :webhookId
      order by d.createdAt desc, d.id desc
      """)
  List<WebhookDelivery> findNewest(UUID webhookId, Limit limit);

  /** Next page of a webhook's deliveries: those after the given position, newest first. */
  @Query(
      """
      select d from WebhookDelivery d
      where d.webhookId = :webhookId and (d.createdAt, d.id) < (:createdAt, :id)
      order by d.createdAt desc, d.id desc
      """)
  List<WebhookDelivery> findNewestBefore(UUID webhookId, Instant createdAt, UUID id, Limit limit);
}
