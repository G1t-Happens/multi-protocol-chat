package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.IncomingHookView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

record IncomingHookResponse(
    UUID id,
    UUID roomId,
    @Schema(description = "The user in whose name the messages of the hook appear") UUID createdBy,
    Instant createdAt,
    @Schema(description = "Where the sender posts its signed messages") String url) {

  static IncomingHookResponse from(IncomingHookView hook) {
    return new IncomingHookResponse(
        hook.id(), hook.roomId(), hook.createdBy(), hook.createdAt(), urlOf(hook));
  }

  static String urlOf(IncomingHookView hook) {
    return "/api/v1/incoming-hooks/" + hook.id();
  }
}
