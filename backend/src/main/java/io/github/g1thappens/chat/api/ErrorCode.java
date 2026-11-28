package io.github.g1thappens.chat.api;

import io.github.g1thappens.chat.service.model.ChatException;
import io.github.g1thappens.chat.service.model.ConflictException;
import io.github.g1thappens.chat.service.model.ForbiddenException;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.InvalidSignatureException;
import io.github.g1thappens.chat.service.model.NotFoundException;
import java.util.Locale;

/**
 * The error codes shared by all protocols. Each protocol maps them to its own idiom, e.g. HTTP or
 * gRPC status codes.
 */
public enum ErrorCode {
  INVALID_ARGUMENT,
  UNAUTHENTICATED,
  FORBIDDEN,
  NOT_FOUND,
  CONFLICT,
  RESOURCE_EXHAUSTED,
  INTERNAL;

  /** Stable, protocol-neutral value such as {@code not_found}. */
  public String value() {
    return name().toLowerCase(Locale.ROOT);
  }

  /** No default branch, so a new {@link ChatException} doesn't compile until it has a code. */
  public static ErrorCode of(ChatException exception) {
    return switch (exception) {
      case InvalidInputException _ -> INVALID_ARGUMENT;
      case InvalidSignatureException _ -> UNAUTHENTICATED;
      case ForbiddenException _ -> FORBIDDEN;
      case NotFoundException _ -> NOT_FOUND;
      case ConflictException _ -> CONFLICT;
    };
  }
}
