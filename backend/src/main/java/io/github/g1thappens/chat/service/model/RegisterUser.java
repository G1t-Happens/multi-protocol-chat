package io.github.g1thappens.chat.service.model;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Registers a new user. Only valid instances can be created. */
public record RegisterUser(String username, String displayName, String password) {

  private static final Pattern USERNAME = Pattern.compile(Limits.USERNAME_PATTERN);

  public RegisterUser {
    Require.present("username", username);
    if (!USERNAME.matcher(username).matches()) {
      throw new InvalidInputException("username", "must be 3-32 characters of a-z, 0-9 and _");
    }
    Require.text("displayName", displayName, Limits.DISPLAY_NAME_MAX);
    Require.present("password", password);
    if (password.length() < Limits.PASSWORD_MIN
        || password.getBytes(StandardCharsets.UTF_8).length > Limits.PASSWORD_MAX_BYTES) {
      throw new InvalidInputException(
          "password",
          "must have at least %d characters and at most %d bytes in UTF-8"
              .formatted(Limits.PASSWORD_MIN, Limits.PASSWORD_MAX_BYTES));
    }
  }

  @Override
  public String toString() {
    return "RegisterUser[username=%s, displayName=%s, password=***]"
        .formatted(username, displayName);
  }
}
