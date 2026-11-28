package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.UserView;
import java.time.Instant;
import java.util.UUID;

record UserResponse(UUID id, String username, String displayName, Instant createdAt) {

  static UserResponse from(UserView user) {
    return new UserResponse(user.id(), user.username(), user.displayName(), user.createdAt());
  }
}
