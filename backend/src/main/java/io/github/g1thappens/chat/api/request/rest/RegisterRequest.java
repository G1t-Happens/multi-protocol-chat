package io.github.g1thappens.chat.api.request.rest;

import static io.github.g1thappens.chat.service.model.Limits.DISPLAY_NAME_MAX;
import static io.github.g1thappens.chat.service.model.Limits.PASSWORD_MAX_BYTES;
import static io.github.g1thappens.chat.service.model.Limits.PASSWORD_MIN;
import static io.github.g1thappens.chat.service.model.Limits.USERNAME_PATTERN;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record RegisterRequest(
    @NotNull @Pattern(regexp = USERNAME_PATTERN) String username,
    @NotBlank @Size(min = 1, max = DISPLAY_NAME_MAX) String displayName,
    // 72 bytes are at most 72 characters, RegisterUser checks the actual byte limit
    @Schema(description = "At least 12 characters and at most 72 bytes in UTF-8")
        @NotNull @Size(min = PASSWORD_MIN, max = PASSWORD_MAX_BYTES) String password) {

  @Override
  public String toString() {
    return "RegisterRequest[username=%s, displayName=%s, password=***]"
        .formatted(username, displayName);
  }
}
