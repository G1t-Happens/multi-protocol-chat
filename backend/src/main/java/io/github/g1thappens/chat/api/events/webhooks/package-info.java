/**
 * Incoming webhooks: external senders like bots post messages to a room without an access token.
 * Each request is signed after Standard Webhooks with the secret of its hook, and a repeated
 * request stores no second message.
 */
@NullMarked
package io.github.g1thappens.chat.api.events.webhooks;

import org.jspecify.annotations.NullMarked;
