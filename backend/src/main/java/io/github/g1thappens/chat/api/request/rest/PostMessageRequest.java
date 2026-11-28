package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.Limits;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

record PostMessageRequest(
    @NotBlank @Size(min = 1, max = Limits.MESSAGE_TEXT_MAX) String text,
    @Schema(
            description =
                "Idempotency key chosen by the client, for example a UUID. A retry with the same"
                    + " key and text returns the original message; a different text is a conflict.")
        @Size(min = 1, max = Limits.CLIENT_MESSAGE_ID_MAX) @Nullable String clientMessageId) {}
