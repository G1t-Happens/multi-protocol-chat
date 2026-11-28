package io.github.g1thappens.chat.service.model;

/**
 * An incoming hook right after creation, with the secret its sender signs requests with. The secret
 * is only shown this once; {@code toString()} never reveals it.
 */
public record CreatedIncomingHookView(IncomingHookView hook, String secret) {

  @Override
  public String toString() {
    return "CreatedIncomingHookView[hook=%s, secret=***]".formatted(hook);
  }
}
