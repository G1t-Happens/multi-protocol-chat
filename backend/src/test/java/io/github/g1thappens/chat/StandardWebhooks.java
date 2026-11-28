package io.github.g1thappens.chat;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Standard Webhooks signatures, computed like a webhook receiver or sender would, without the code
 * of the application.
 */
final class StandardWebhooks {

  private StandardWebhooks() {}

  /** The {@code webhook-signature} of a request: {@code v1,} and the Base64 of the HMAC-SHA256. */
  static String sign(String secret, String webhookId, long timestamp, String body) {
    try {
      var key = Base64.getDecoder().decode(secret.substring("whsec_".length()));
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      var signed = webhookId + "." + timestamp + "." + body;
      return "v1,"
          + Base64.getEncoder()
              .encodeToString(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException unavailable) {
      throw new IllegalStateException(unavailable);
    }
  }
}
