package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.service.model.WebhookHeaders;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signs and verifies webhooks after Standard Webhooks, for outgoing webhooks and incoming hooks
 * alike. The signature is the HMAC-SHA256 of {@code {webhook-id}.{webhook-timestamp}.{body}}, keyed
 * with the Base64-decoded part of the secret after {@code whsec_}, and travels as {@code
 * v1,<Base64>} in the {@code webhook-signature} header.
 */
final class WebhookSigner {

  private static final String SECRET_PREFIX = "whsec_";
  private static final String VERSION_PREFIX = "v1,";
  private static final String ALGORITHM = "HmacSHA256";

  /** The standard asks for 24 to 64 random bytes. */
  private static final int SECRET_BYTES = 32;

  private WebhookSigner() {}

  /** A new secret: random bytes, Base64-encoded behind {@code whsec_}. */
  static String newSecret(SecureRandom random) {
    var key = new byte[SECRET_BYTES];
    random.nextBytes(key);
    return SECRET_PREFIX + Base64.getEncoder().encodeToString(key);
  }

  /**
   * The {@code webhook-signature} of an attempt.
   *
   * @param timestamp the time of the attempt in Unix seconds
   * @param payload the body exactly as sent
   */
  static String sign(String secret, String webhookId, long timestamp, byte[] payload) {
    try {
      var mac = Mac.getInstance(ALGORITHM);
      mac.init(new SecretKeySpec(key(secret), ALGORITHM));
      // concatenated, not formatted: %d follows the locale, which may change the digits
      mac.update((webhookId + "." + timestamp + ".").getBytes(StandardCharsets.UTF_8));
      return VERSION_PREFIX + Base64.getEncoder().encodeToString(mac.doFinal(payload));
    } catch (GeneralSecurityException unavailable) {
      throw new IllegalStateException("Every Java runtime supports " + ALGORITHM, unavailable);
    }
  }

  /**
   * Whether a received request proves that its sender knows the secret: all three headers are
   * there, the timestamp is within the tolerance around now, and one of the signatures in the
   * header matches. Several signatures let a sender rotate its secret without downtime.
   *
   * <p>Each signature is compared in constant time, so the comparison reveals nothing about the
   * expected one.
   *
   * @param payload the body exactly as received, before any parsing
   */
  static boolean verify(
      String secret, WebhookHeaders headers, byte[] payload, Instant now, Duration tolerance) {
    var webhookId = headers.id();
    var timestamp = headers.timestamp();
    var signatures = headers.signature();
    if (webhookId == null || timestamp == null || signatures == null) {
      return false;
    }
    long seconds;
    try {
      seconds = Long.parseLong(timestamp);
    } catch (NumberFormatException notANumber) {
      return false;
    }
    var nowSeconds = now.getEpochSecond();
    if (seconds < nowSeconds - tolerance.toSeconds()
        || seconds > nowSeconds + tolerance.toSeconds()) {
      return false;
    }
    var expected = sign(secret, webhookId, seconds, payload).getBytes(StandardCharsets.UTF_8);
    for (var signature : signatures.split(" ", -1)) {
      if (MessageDigest.isEqual(signature.getBytes(StandardCharsets.UTF_8), expected)) {
        return true;
      }
    }
    return false;
  }

  private static byte[] key(String secret) {
    var encoded =
        secret.startsWith(SECRET_PREFIX) ? secret.substring(SECRET_PREFIX.length()) : secret;
    return Base64.getDecoder().decode(encoded);
  }
}
