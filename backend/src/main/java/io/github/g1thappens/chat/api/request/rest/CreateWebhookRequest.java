package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.Limits;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record CreateWebhookRequest(
    @Schema(
            description =
                "Absolute https URL that receives the messages; plain http only in the dev profile",
            example = "https://example.com/hooks/chat")
        @NotBlank @Size(max = Limits.WEBHOOK_URL_MAX) String url) {}
