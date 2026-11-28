package io.github.g1thappens.chat.service.model;

/**
 * A signed request doesn't prove that its sender knows the secret: a signature header is missing,
 * no signature matches, or the timestamp is outside the tolerance. The message never says which, so
 * it gives a forger no hint.
 */
public final class InvalidSignatureException extends ChatException {

  public InvalidSignatureException() {
    super("The signature is missing, invalid or outside the time tolerance");
  }
}
