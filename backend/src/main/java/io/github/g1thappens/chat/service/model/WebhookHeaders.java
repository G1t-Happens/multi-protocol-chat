package io.github.g1thappens.chat.service.model;

import org.jspecify.annotations.Nullable;

/**
 * The Standard Webhooks headers of a received request. Any of them may be missing, which fails the
 * signature check.
 *
 * @param id {@code webhook-id}: the sender's ID of the message, the same in every attempt
 * @param timestamp {@code webhook-timestamp}: the time of the attempt in Unix seconds
 * @param signature {@code webhook-signature}: one or more signatures, separated by spaces
 */
public record WebhookHeaders(
    @Nullable String id, @Nullable String timestamp, @Nullable String signature) {}
