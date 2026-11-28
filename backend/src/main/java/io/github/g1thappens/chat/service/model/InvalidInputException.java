package io.github.g1thappens.chat.service.model;

import java.util.List;

/** The input breaks a rule, for example a message text that is too long. */
public final class InvalidInputException extends ChatException {

  private final List<FieldViolation> violations;

  public InvalidInputException(String field, String detail) {
    super(field + " " + detail);
    this.violations = List.of(new FieldViolation(field, detail));
  }

  public List<FieldViolation> violations() {
    return violations;
  }
}
