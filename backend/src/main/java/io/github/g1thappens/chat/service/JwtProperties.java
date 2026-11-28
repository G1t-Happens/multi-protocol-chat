package io.github.g1thappens.chat.service;

import java.time.Duration;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the self-issued access tokens (HS256).
 *
 * @param secret Base64-encoded HMAC key with at least 256 bits; only comes from the environment
 *     variable {@code CHAT_SECURITY_JWT_SECRET}, so the app doesn't start without one
 * @param issuer value of the {@code iss} claim
 * @param audience value of the {@code aud} claim
 * @param ttl lifetime of an access token
 */
@ConfigurationProperties("chat.security.jwt")
public record JwtProperties(
    String secret,
    @DefaultValue("chat-showcase") String issuer,
    @DefaultValue("chat-api") String audience,
    @DefaultValue("15m") Duration ttl) {

  private static final int MIN_SECRET_BYTES = 32;

  public JwtProperties {
    if (decodedLength(secret) < MIN_SECRET_BYTES) {
      throw new IllegalArgumentException(
          "chat.security.jwt.secret must be Base64 and decode to at least "
              + MIN_SECRET_BYTES
              + " bytes; generate one with: openssl rand -base64 32");
    }
  }

  public SecretKey secretKey() {
    return new SecretKeySpec(Base64.getDecoder().decode(secret), "HmacSHA256");
  }

  @Override
  public String toString() {
    return "JwtProperties[secret=***, issuer=%s, audience=%s, ttl=%s]"
        .formatted(issuer, audience, ttl);
  }

  /** The binder passes {@code null} if the variable isn't set at all. */
  private static int decodedLength(@Nullable String secret) {
    if (secret == null) {
      return 0;
    }
    try {
      return Base64.getDecoder().decode(secret).length;
    } catch (IllegalArgumentException notBase64) {
      return 0;
    }
  }
}
