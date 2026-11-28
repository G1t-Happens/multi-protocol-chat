package io.github.g1thappens.chat.service.model;

import org.jspecify.annotations.Nullable;

/**
 * Invariant checks for commands. A failed check throws {@link InvalidInputException} for the named
 * field.
 *
 * <p>The parameters accept {@code null} on purpose: deserializers bypass the type system, e.g. when
 * a JSON field is missing, and that has to become invalid input, not a {@link
 * NullPointerException}.
 */
final class Require {

  private Require() {}

  static void present(String field, @Nullable Object value) {
    if (value == null) {
      throw new InvalidInputException(field, "is required");
    }
  }

  /**
   * Requires 1 to {@code maxLength} characters of text that isn't blank.
   *
   * <p>Text means what PostgreSQL stores unchanged: no control characters except tab and line
   * breaks ({@code U+0000} can't be stored at all) and no half of a surrogate pair, which would end
   * up as {@code ?}. Blank is whatever any PostgreSQL locale may count as space, so the database
   * check never fails: {@link Character#isWhitespace} plus the no-break spaces of {@link
   * Character#isSpaceChar}.
   */
  static void text(String field, @Nullable String value, int maxLength) {
    if (value == null
        || value.length() > maxLength
        || value.codePoints().allMatch(Require::isSpace)) {
      throw new InvalidInputException(
          field, "must be 1-%d characters and not blank".formatted(maxLength));
    }
    if (!value.codePoints().allMatch(Require::isText)) {
      throw new InvalidInputException(
          field, "must be valid Unicode without control characters other than tab and line breaks");
    }
  }

  private static boolean isSpace(int codePoint) {
    return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
  }

  /** {@link String#codePoints()} returns half of a surrogate pair on its own. */
  private static boolean isText(int codePoint) {
    var type = Character.getType(codePoint);
    if (type == Character.SURROGATE) {
      return false;
    }
    return type != Character.CONTROL || codePoint == '\t' || codePoint == '\n' || codePoint == '\r';
  }
}
