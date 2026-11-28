package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.service.model.StreamTicket;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Issues one-time tickets that stand in for an access token when a browser opens a stream: neither
 * {@code EventSource} nor {@code WebSocket} can send an {@code Authorization} header, and an access
 * token in a URL would end up in logs.
 *
 * <p>A ticket only points to its access token. Redeeming it returns the token, which then goes
 * through the same validation as any other, so a ticket never outlives its token. Tickets are kept
 * in memory, which is enough for a single instance.
 */
@Service
public class StreamTickets {

  private static final int TICKET_BYTES = 32;
  private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

  private final Map<String, Entry> tickets = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();
  private final Duration ttl;
  private final Clock clock;

  public StreamTickets(StreamProperties properties, Clock clock) {
    this.ttl = properties.ticketTtl();
    this.clock = clock;
  }

  /** Issues a ticket for the given access token, valid once and for a short time. */
  public StreamTicket issue(String accessToken) {
    var now = clock.instant();
    tickets.values().removeIf(entry -> !entry.expiresAt().isAfter(now)); // keeps the map small
    var bytes = new byte[TICKET_BYTES];
    random.nextBytes(bytes);
    var ticket = ENCODER.encodeToString(bytes);
    tickets.put(ticket, new Entry(accessToken, now.plus(ttl)));
    return new StreamTicket(ticket, ttl);
  }

  /** Redeems a ticket: only the first attempt within its lifetime yields the access token. */
  public Optional<String> redeem(String ticket) {
    var entry = tickets.remove(ticket);
    return entry != null && entry.expiresAt().isAfter(clock.instant())
        ? Optional.of(entry.accessToken())
        : Optional.empty();
  }

  private record Entry(String accessToken, Instant expiresAt) {

    @Override
    public String toString() {
      return "Entry[accessToken=***, expiresAt=%s]".formatted(expiresAt);
    }
  }
}
