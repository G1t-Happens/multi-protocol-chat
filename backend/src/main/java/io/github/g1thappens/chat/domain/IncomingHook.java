package io.github.g1thappens.chat.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * An incoming hook: an external sender like a bot posts messages to the room, signed with the
 * secret. The messages appear in the name of the user who created the hook.
 */
@Entity
@Table(name = "incoming_hooks")
public class IncomingHook {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  @SuppressWarnings("NullAway.Init") // assigned by Hibernate on persist
  private UUID id;

  private UUID roomId;
  private String secret;
  private UUID createdBy;
  private Instant createdAt;

  @SuppressWarnings("NullAway.Init")
  protected IncomingHook() {} // for JPA

  public IncomingHook(UUID roomId, String secret, UUID createdBy, Instant createdAt) {
    this.roomId = roomId;
    this.secret = secret;
    this.createdBy = createdBy;
    this.createdAt = createdAt;
  }

  public UUID getId() {
    return id;
  }

  public UUID getRoomId() {
    return roomId;
  }

  public String getSecret() {
    return secret;
  }

  public UUID getCreatedBy() {
    return createdBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
