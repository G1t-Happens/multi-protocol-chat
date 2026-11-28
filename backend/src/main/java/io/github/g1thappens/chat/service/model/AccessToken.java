package io.github.g1thappens.chat.service.model;

import java.time.Duration;

/** A signed bearer token. {@code toString()} never reveals it. */
public record AccessToken(String value, Duration expiresIn) {

  @Override
  public String toString() {
    return "AccessToken[value=***, expiresIn=%s]".formatted(expiresIn);
  }
}
