package io.github.g1thappens.chat.service;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Detects violations of named database constraints. Letting the database reject a duplicate is
 * race-free, unlike checking before the insert.
 */
final class DatabaseConstraints {

  private DatabaseConstraints() {}

  static boolean violates(DataIntegrityViolationException exception, String constraintName) {
    return exception.getCause() instanceof ConstraintViolationException violation
        && constraintName.equals(violation.getConstraintName());
  }
}
