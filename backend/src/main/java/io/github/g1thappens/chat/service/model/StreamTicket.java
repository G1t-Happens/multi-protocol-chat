package io.github.g1thappens.chat.service.model;

import java.time.Duration;

/** A one-time credential for opening a single stream. {@code toString()} never reveals it. */
public record StreamTicket(String value, Duration expiresIn) {

  @Override
  public String toString() {
    return "StreamTicket[value=***, expiresIn=%s]".formatted(expiresIn);
  }
}
