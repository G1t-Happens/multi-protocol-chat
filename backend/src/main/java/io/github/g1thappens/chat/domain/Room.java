package io.github.g1thappens.chat.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** A public chat room. It numbers its messages without gaps. */
@Entity
@Table(name = "rooms")
public class Room {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  @SuppressWarnings("NullAway.Init") // assigned by Hibernate on persist
  private UUID id;

  private String name;
  private UUID createdBy;
  private long lastMessageSeq;
  private Instant createdAt;

  @SuppressWarnings("NullAway.Init")
  protected Room() {} // for JPA

  public Room(String name, UUID createdBy, Instant createdAt) {
    this.name = name;
    this.createdBy = createdBy;
    this.createdAt = createdAt;
  }

  /**
   * Reserves the sequence number of the next message.
   *
   * <p>The caller has to hold this room's row lock until its transaction commits. Then numbers are
   * gapless, unique and follow the commit order, which pagination and stream resume rely on.
   */
  public long allocateMessageSeq() {
    return ++lastMessageSeq;
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public UUID getCreatedBy() {
    return createdBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
