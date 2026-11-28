package io.github.g1thappens.chat.service.model;

/**
 * A webhook right after registration, with the secret that signs its deliveries. The secret is only
 * shown this once; {@code toString()} never reveals it.
 */
public record CreatedWebhookView(WebhookView webhook, String secret) {

  @Override
  public String toString() {
    return "CreatedWebhookView[webhook=%s, secret=***]".formatted(webhook);
  }
}
