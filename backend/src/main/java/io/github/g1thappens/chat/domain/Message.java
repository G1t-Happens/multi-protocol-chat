package io.github.g1thappens.chat.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/** A chat message. Messages are append-only, so Hibernate never dirty-checks them. */
@Entity
@Table(name = "messages")
@Immutable
public class Message {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  @SuppressWarnings("NullAway.Init") // assigned by Hibernate on persist
  private UUID id;

  private UUID roomId;
  private long seq;
  private UUID authorId;
  private String text;
  private @Nullable String clientMessageId;
  private Instant createdAt;

  @SuppressWarnings("NullAway.Init")
  protected Message() {} // for JPA

  public Message(
      UUID roomId,
      long seq,
      UUID authorId,
      String text,
      @Nullable String clientMessageId,
      Instant createdAt) {
    this.roomId = roomId;
    this.seq = seq;
    this.authorId = authorId;
    this.text = text;
    this.clientMessageId = clientMessageId;
    this.createdAt = createdAt;
  }

  public UUID getId() {
    return id;
  }

  public UUID getRoomId() {
    return roomId;
  }

  public long getSeq() {
    return seq;
  }

  public UUID getAuthorId() {
    return authorId;
  }

  public String getText() {
    return text;
  }

  public @Nullable String getClientMessageId() {
    return clientMessageId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
