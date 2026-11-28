package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.AccessToken;
import io.swagger.v3.oas.annotations.media.Schema;

record TokenResponse(
    String accessToken,
    @Schema(example = "Bearer") String tokenType,
    @Schema(description = "Lifetime of the access token in seconds", example = "900")
        long expiresIn) {

  static TokenResponse from(AccessToken token) {
    return new TokenResponse(token.value(), "Bearer", token.expiresIn().toSeconds());
  }

  @Override
  public String toString() {
    return "TokenResponse[accessToken=***, tokenType=%s, expiresIn=%d]"
        .formatted(tokenType, expiresIn);
  }
}
