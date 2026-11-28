package io.github.g1thappens.chat;

import java.util.UUID;

/** Unique values, so tests stay independent without cleaning the database. */
public final class TestData {

  public static final String PASSWORD = "correct horse battery staple";

  private TestData() {}

  /** A fresh username that satisfies {@code [a-z0-9_]{3,32}}. */
  public static String username() {
    return "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
  }

  public static String roomName() {
    return "room " + UUID.randomUUID();
  }
}
