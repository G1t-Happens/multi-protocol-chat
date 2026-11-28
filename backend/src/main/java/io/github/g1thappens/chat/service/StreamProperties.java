package io.github.g1thappens.chat.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the live room subscriptions.
 *
 * @param replayLimit max stored messages replayed to a resuming subscriber, the newest ones; the
 *     subscriber notices skipped ones by the jump in {@code seq}
 * @param subscriberBuffer max events buffered for one subscriber; a subscriber that falls further
 *     behind only loses its own subscription
 * @param ticketTtl lifetime of a stream ticket
 */
@ConfigurationProperties("chat.streams")
public record StreamProperties(
    @DefaultValue("1000") int replayLimit,
    @DefaultValue("256") int subscriberBuffer,
    @DefaultValue("30s") Duration ticketTtl) {

  public StreamProperties {
    if (replayLimit < 1 || subscriberBuffer < 1 || !ticketTtl.isPositive()) {
      throw new IllegalArgumentException(
          "chat.streams.replay-limit, subscriber-buffer and ticket-ttl must be positive");
    }
  }
}
