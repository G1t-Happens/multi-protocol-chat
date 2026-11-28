package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.service.model.InvalidInputException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Encodes keyset positions as opaque cursors: {@code v1:<position>} as base64url without padding.
 * The version prefix lets the format change later without misreading old cursors.
 */
final class CursorCodec {

  private static final String VERSION = "v1:";
  private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

  private CursorCodec() {}

  /** Position in a list ordered by {@code (createdAt, id)}. */
  record Position(Instant createdAt, UUID id) {}

  static String encode(long seq) {
    return encode(Long.toString(seq));
  }

  static String encode(Position position) {
    return encode(position.createdAt() + "/" + position.id());
  }

  static long decodeSeq(String cursor) {
    try {
      return Long.parseLong(decode(cursor));
    } catch (IllegalArgumentException malformed) {
      throw invalid();
    }
  }

  static Position decodePosition(String cursor) {
    try {
      var parts = decode(cursor).split("/", -1);
      if (parts.length != 2) {
        throw invalid();
      }
      return new Position(Instant.parse(parts[0]), UUID.fromString(parts[1]));
    } catch (IllegalArgumentException | DateTimeException malformed) {
      throw invalid();
    }
  }

  private static String encode(String position) {
    return ENCODER.encodeToString((VERSION + position).getBytes(StandardCharsets.UTF_8));
  }

  private static String decode(String cursor) {
    var plain = new String(DECODER.decode(cursor), StandardCharsets.UTF_8);
    if (!plain.startsWith(VERSION)) {
      throw invalid();
    }
    return plain.substring(VERSION.length());
  }

  private static InvalidInputException invalid() {
    return new InvalidInputException("cursor", "is invalid");
  }
}
