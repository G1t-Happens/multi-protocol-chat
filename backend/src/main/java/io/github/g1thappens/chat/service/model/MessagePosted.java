package io.github.g1thappens.chat.service.model;

import java.util.UUID;

/**
 * Domain event: a new message was stored. Published once inside the posting transaction and
 * consumed after the commit; a retried send with the same {@code clientMessageId} publishes none.
 */
public record MessagePosted(UUID eventId, MessageView message) {}
