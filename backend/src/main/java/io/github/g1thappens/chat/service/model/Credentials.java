package io.github.g1thappens.chat.service.model;

/**
 * Login data. Only requires both fields; password rules aren't checked here, so a failed login
 * never reveals which rule a password breaks.
 */
public record Credentials(String username, String password) {

  public Credentials {
    Require.present("username", username);
    Require.present("password", password);
  }

  @Override
  public String toString() {
    return "Credentials[username=%s, password=***]".formatted(username);
  }
}
