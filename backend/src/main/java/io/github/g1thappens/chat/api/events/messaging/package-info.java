/**
 * Events over RabbitMQ: every stored message is published as a CloudEvent after its commit, and two
 * consumers read it, one counting room statistics and one delivering webhooks. Delivery is at least
 * once, so both consumers are idempotent; an event that fails for good ends up in a dead letter
 * queue instead of being retried forever.
 */
@NullMarked
package io.github.g1thappens.chat.api.events.messaging;

import org.jspecify.annotations.NullMarked;
