/**
 * The trace view of the playground: spans of recent traces, kept in memory and served over HTTP,
 * only with {@code chat.traces.enabled}. A browser starts the trace itself with a {@code
 * traceparent} header and can then follow its request through the server, RabbitMQ and every open
 * stream.
 */
@NullMarked
package io.github.g1thappens.chat.api.trace;

import org.jspecify.annotations.NullMarked;
