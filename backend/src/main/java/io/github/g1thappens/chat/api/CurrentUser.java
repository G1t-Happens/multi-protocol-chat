package io.github.g1thappens.chat.api;

import java.security.Principal;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;

/** The user behind the current call. */
public final class CurrentUser {

  private CurrentUser() {}

  /** All transports authenticate with an access token whose subject is the user ID. */
  public static UUID id(Principal principal) {
    return UUID.fromString(principal.getName());
  }

  /**
   * The user of the call on the current thread, for transports like gRPC that keep the
   * authentication in the security context instead of passing it to the handler.
   */
  public static UUID id() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    return id(Objects.requireNonNull(authentication, "the call is secured"));
  }
}
