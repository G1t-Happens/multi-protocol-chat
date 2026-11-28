package io.github.g1thappens.chat.service.model;

/** One invalid input field, named in the camelCase of the service layer. */
public record FieldViolation(String field, String detail) {}
