package io.github.g1thappens.chat.service.model;

import io.github.g1thappens.chat.domain.User;
import java.time.Instant;
import java.util.UUID;

/** A registered user, without the password hash. */
public record UserView(UUID id, String username, String displayName, Instant createdAt) {

  public static UserView from(User user) {
    return new UserView(
        user.getId(), user.getUsername(), user.getDisplayName(), user.getCreatedAt());
  }
}
