package io.github.g1thappens.chat.service.model;

/**
 * Input limits, shared by the commands and the REST DTOs so both enforce the same values.
 *
 * <p>Lengths count UTF-16 chars ({@link String#length()}). The database checks them again with
 * {@code char_length}, which counts code points and so is never stricter. The same goes for its
 * check that a text isn't blank: the commands count every character as space that any PostgreSQL
 * locale may count, and they refuse what it can't store unchanged, like {@code U+0000}.
 */
public final class Limits {

  public static final String USERNAME_PATTERN = "[a-z0-9_]{3,32}";
  public static final int DISPLAY_NAME_MAX = 64;
  public static final int PASSWORD_MIN = 12;

  /** bcrypt only uses the first 72 bytes of a password, so longer ones are rejected. */
  public static final int PASSWORD_MAX_BYTES = 72;

  public static final int ROOM_NAME_MAX = 64;
  public static final int MESSAGE_TEXT_MAX = 4000;
  public static final int CLIENT_MESSAGE_ID_MAX = 64;
  public static final int PAGE_SIZE_DEFAULT = 20;
  public static final int PAGE_SIZE_MAX = 100;
  public static final int WEBHOOK_URL_MAX = 2048;
  public static final int WEBHOOKS_PER_ROOM_MAX = 10;
  public static final int INCOMING_HOOKS_PER_ROOM_MAX = 10;

  private Limits() {}
}
