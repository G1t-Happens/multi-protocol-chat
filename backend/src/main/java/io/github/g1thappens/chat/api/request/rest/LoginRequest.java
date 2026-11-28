package io.github.g1thappens.chat.api.request.rest;

import jakarta.validation.constraints.NotNull;

record LoginRequest(@NotNull String username, @NotNull String password) {

  @Override
  public String toString() {
    return "LoginRequest[username=%s, password=***]".formatted(username);
  }
}
